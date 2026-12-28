package com.connect_screen.mirror.job;

import static android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Surface;
import android.media.projection.MediaProjection;

import com.connect_screen.mirror.DisplaylinkState;
import com.connect_screen.mirror.FloatingButtonService;
import com.connect_screen.mirror.Pref;
import com.connect_screen.mirror.State;
import com.displaylink.manager.NativeDriver;

import java.nio.ByteBuffer;

public class AutoRotateAndScaleForDisplaylink {
    public static volatile AutoRotateAndScaleForDisplaylink instance;
    private final VirtualDisplayArgs virtualDisplayArgs;
    private OrientationChangeCallback orientationChangeCallback;
    private EGLDisplay eglDisplay;
    private EGLConfig eglConfig;
    private EGLContext eglContext;
    private EGLSurface eglSurface;
    private int[] fbo = new int[1];
    private int[] tempTexture = new int[1];
    private int portraitInputTextureId = -1;
    private int landscapeInputTextureId = -1;
    private PortraitRenderer portraitRenderer;
    private LandscapeRenderer landscapeRenderer;
    private boolean autoRotate;
    private boolean autoScale;
    private SurfaceTexture portraitInputSurfaceTexture;
    private Surface portraitInputSurface;
    private SurfaceTexture landscapeInputSurfaceTexture;
    private Surface landscapeInputSurface;
    private Surface currentSurface;
    private int virtualDisplayId;
    private DisplayManager displayManager;
    private Handler renderHandler;
    private HandlerThread renderThread;
    private boolean ownsVirtualDisplay;
    private volatile VirtualDisplay ownedVirtualDisplay;
    private volatile boolean released;

    public AutoRotateAndScaleForDisplaylink(VirtualDisplayArgs virtualDisplayArgs, Context context) {
        if (virtualDisplayArgs == null || context == null) {
            throw new IllegalArgumentException("Displaylink 渲染参数或上下文为空");
        }
        if (virtualDisplayArgs.width <= 0 || virtualDisplayArgs.height <= 0
                || virtualDisplayArgs.dpi <= 0) {
            throw new IllegalArgumentException("Displaylink 渲染尺寸或 DPI 无效");
        }
        DisplayManager targetDisplayManager =
                (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        if (targetDisplayManager == null || State.displaylinkState == null) {
            throw new IllegalStateException("无法获取 Displaylink 所需的系统服务");
        }
        if (instance != null) {
            instance.release();
        }
        instance = this;
        this.virtualDisplayArgs = virtualDisplayArgs;
        this.displayManager = targetDisplayManager;
        this.eglDisplay = EGL14.EGL_NO_DISPLAY;
        this.eglContext = EGL14.EGL_NO_CONTEXT;
        this.eglSurface = EGL14.EGL_NO_SURFACE;

        autoRotate = Pref.getAutoRotate();
        autoScale = Pref.getAutoScale();

        DisplaylinkState displaylinkState = State.displaylinkState;
        displaylinkState.stopHandlerThread();
        renderThread = new HandlerThread("ListenOpenglAndPostFrame");
        renderThread.start();
        renderHandler = new Handler(renderThread.getLooper());
        displaylinkState.handlerThread = renderThread;
        displaylinkState.handler = renderHandler;
        if (!renderHandler.post(() -> {
            if (released) {
                return;
            }
            try {
                start(targetDisplayManager);
            } catch (Exception exception) {
                State.log("初始化 Displaylink 渲染失败: " + exception.getMessage());
                releaseInternal(ownsVirtualDisplay);
            }
        })) {
            State.log("提交 Displaylink 渲染初始化失败");
            releaseInternal(false);
            return;
        }
        // 只在autoRotate为true时注册屏幕方向变化监听
        if (autoRotate) {
            orientationChangeCallback = new OrientationChangeCallback();
            try {
                targetDisplayManager.registerDisplayListener(orientationChangeCallback, renderHandler);
            } catch (RuntimeException exception) {
                orientationChangeCallback = null;
                State.log("注册 Displaylink 方向监听失败: " + exception.getMessage());
            }
        }
    }

    public void release() {
        releaseInternal(false);
    }

    private synchronized void releaseInternal(boolean stopOwnedVirtualDisplay) {
        if (released) {
            return;
        }
        released = true;
        if (instance == this) {
            instance = null;
        }
        if (orientationChangeCallback != null && displayManager != null) {
            try {
                displayManager.unregisterDisplayListener(orientationChangeCallback);
            } catch (RuntimeException exception) {
                State.log("注销 Displaylink 方向监听失败: " + exception.getMessage());
            }
            orientationChangeCallback = null;
        }

        DisplaylinkState displaylinkState = State.displaylinkState;
        if (stopOwnedVirtualDisplay && displaylinkState != null && ownsVirtualDisplay) {
            if (displaylinkState.getVirtualDisplay() == ownedVirtualDisplay) {
                displaylinkState.stopVirtualDisplay();
            }
            ownsVirtualDisplay = false;
            ownedVirtualDisplay = null;
        }

        final Handler handler = renderHandler;
        final HandlerThread thread = renderThread;
        if (handler != null) {
            try {
                handler.removeCallbacksAndMessages(null);
            } catch (RuntimeException exception) {
                State.log("清理 Displaylink 渲染队列失败: " + exception.getMessage());
            }
        }
        Runnable cleanup = () -> {
            try {
                releaseGlResources();
            } finally {
                clearRenderThreadReferences(displaylinkState, handler, thread);
                if (thread != null) {
                    thread.quitSafely();
                }
            }
        };
        if (handler != null && handler.getLooper() != null) {
            if (Looper.myLooper() == handler.getLooper()) {
                cleanup.run();
                return;
            }
            try {
                if (handler.post(cleanup)) {
                    return;
                }
            } catch (RuntimeException exception) {
                State.log("提交 Displaylink 资源释放任务失败: " + exception.getMessage());
            }
        }
        releaseJavaSurfaces();
        clearRenderThreadReferences(displaylinkState, handler, thread);
        if (thread != null) {
            thread.quitSafely();
        }
        State.log("Displaylink 渲染线程已停止，OpenGL 句柄将由系统回收");
    }

    private void releaseGlResources() {
        releaseJavaSurfaces();

        PortraitRenderer currentPortraitRenderer = portraitRenderer;
        portraitRenderer = null;
        if (currentPortraitRenderer != null) {
            try {
                currentPortraitRenderer.release();
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink 竖屏渲染器失败: " + exception.getMessage());
            }
        }
        LandscapeRenderer currentLandscapeRenderer = landscapeRenderer;
        landscapeRenderer = null;
        if (currentLandscapeRenderer != null) {
            try {
                currentLandscapeRenderer.release();
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink 横屏渲染器失败: " + exception.getMessage());
            }
        }

        int[] inputTextures = new int[2];
        int inputTextureCount = 0;
        if (portraitInputTextureId > 0) {
            inputTextures[inputTextureCount++] = portraitInputTextureId;
            portraitInputTextureId = -1;
        }
        if (landscapeInputTextureId > 0) {
            inputTextures[inputTextureCount++] = landscapeInputTextureId;
            landscapeInputTextureId = -1;
        }
        if (inputTextureCount > 0) {
            try {
                GLES20.glDeleteTextures(inputTextureCount, inputTextures, 0);
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink 输入纹理失败: " + exception.getMessage());
            }
        }
        if (tempTexture[0] != 0) {
            try {
                GLES20.glDeleteTextures(1, tempTexture, 0);
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink 缩放纹理失败: " + exception.getMessage());
            }
            tempTexture[0] = 0;
        }
        if (fbo[0] != 0) {
            try {
                GLES20.glDeleteFramebuffers(1, fbo, 0);
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink FBO 失败: " + exception.getMessage());
            }
            fbo[0] = 0;
        }

        if (eglDisplay != null && eglDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (eglSurface != null && eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, eglSurface);
                }
                if (eglContext != null && eglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(eglDisplay, eglContext);
                }
                EGL14.eglTerminate(eglDisplay);
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink EGL 资源失败: " + exception.getMessage());
            }
        }
        eglSurface = EGL14.EGL_NO_SURFACE;
        eglContext = EGL14.EGL_NO_CONTEXT;
        eglDisplay = EGL14.EGL_NO_DISPLAY;
        eglConfig = null;
        currentSurface = null;
    }

    private void releaseJavaSurfaces() {
        SurfaceTexture portraitTexture = portraitInputSurfaceTexture;
        Surface portraitSurface = portraitInputSurface;
        SurfaceTexture landscapeTexture = landscapeInputSurfaceTexture;
        Surface landscapeSurface = landscapeInputSurface;
        portraitInputSurfaceTexture = null;
        portraitInputSurface = null;
        landscapeInputSurfaceTexture = null;
        landscapeInputSurface = null;

        releaseSurfaceTexture("竖屏", portraitTexture, portraitSurface);
        releaseSurfaceTexture("横屏", landscapeTexture, landscapeSurface);
    }

    private void releaseSurfaceTexture(String name, SurfaceTexture texture, Surface surface) {
        if (texture != null) {
            try {
                texture.setOnFrameAvailableListener(null);
            } catch (RuntimeException exception) {
                State.log("注销 Displaylink " + name + "帧监听失败: " + exception.getMessage());
            }
        }
        if (surface != null) {
            try {
                surface.release();
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink " + name + " Surface 失败: " + exception.getMessage());
            }
        }
        if (texture != null) {
            try {
                texture.release();
            } catch (RuntimeException exception) {
                State.log("释放 Displaylink " + name + " SurfaceTexture 失败: " + exception.getMessage());
            }
        }
    }

    private void clearRenderThreadReferences(DisplaylinkState displaylinkState,
                                             Handler handler, HandlerThread thread) {
        renderHandler = null;
        renderThread = null;
        if (displaylinkState == null) {
            return;
        }
        synchronized (displaylinkState) {
            if (displaylinkState.handler == handler) {
                displaylinkState.handler = null;
            }
            if (displaylinkState.handlerThread == thread) {
                displaylinkState.handlerThread = null;
            }
        }
    }

    private class OrientationChangeCallback implements DisplayManager.DisplayListener {

        @Override
        public void onDisplayAdded(int displayId) {}

        @Override
        public void onDisplayRemoved(int displayId) {
            if (virtualDisplayId == displayId) {
                android.util.Log.i("ListenOpenglAndPostFrame", "display removed, release");
                DisplaylinkState displaylinkState = State.displaylinkState;
                if (displaylinkState != null) {
                    displaylinkState.stopVirtualDisplay();
                }
                release();
            }
        }

        @Override
        public void onDisplayChanged(int displayId) {
            if (!released && displayId == Display.DEFAULT_DISPLAY) {
                updateSurface();
                Handler handler = renderHandler;
                if (handler != null) {
                    try {
                        handler.postDelayed(() -> {
                            if (!released) {
                                updateSurface();
                            }
                        }, 1000);
                    } catch (RuntimeException exception) {
                        State.log("提交 Displaylink 方向检查失败: " + exception.getMessage());
                    }
                }
            }
        }
    }

    private void updateSurface() {
        if (released) {
            return;
        }
        DisplayManager displayManager = this.displayManager;
        DisplaylinkState displaylinkState = State.displaylinkState;
        if (displayManager == null || displaylinkState == null) {
            return;
        }
        try {
            DisplayMetrics metrics = new DisplayMetrics();
            Display defaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
            if (defaultDisplay == null) {
                return;
            }
            defaultDisplay.getRealMetrics(metrics);
            boolean isLandscape = metrics.widthPixels > metrics.heightPixels;
            Surface newSurface = isLandscape ? landscapeInputSurface : portraitInputSurface;
            VirtualDisplay virtualDisplay = displaylinkState.getVirtualDisplay();
            if (newSurface == null || !newSurface.isValid() || virtualDisplay == null
                    || virtualDisplay.getDisplay() == null || newSurface == currentSurface) {
                return;
            }
            if (isLandscape) {
                virtualDisplay.resize(virtualDisplayArgs.width, virtualDisplayArgs.height,
                        virtualDisplayArgs.dpi);
            } else {
                virtualDisplay.resize(virtualDisplayArgs.height, virtualDisplayArgs.width,
                        virtualDisplayArgs.dpi);
            }
            displaylinkState.setVirtualDisplaySurface(newSurface);
            currentSurface = newSurface;
        } catch (RuntimeException exception) {
            State.log("更新 Displaylink 方向失败: " + exception.getMessage());
        }
    }

    public void start(DisplayManager displayManager) {
        if (released || displayManager == null || virtualDisplayArgs == null) {
            return;
        }
        int width = virtualDisplayArgs.width;
        int height = virtualDisplayArgs.height;
        if (width <= 0 || height <= 0 || State.displaylinkState == null) {
            throw new IllegalArgumentException("Displaylink 渲染尺寸无效");
        }
        // 初始化 EGL
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            throw new RuntimeException("无法获取 EGL 显示连接");
        }

        int[] version = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw new RuntimeException("无法初始化 EGL");
        }

        // 配置 EGL
        int[] configAttribs = {
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
        };

        EGLConfig[] configs = new EGLConfig[1];
        int[] numConfigs = new int[1];
        if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0,
                configs, 0, 1, numConfigs, 0)
                || numConfigs[0] == 0 || configs[0] == null) {
            throw new IllegalStateException("无法选择 EGL 配置");
        }
        eglConfig = configs[0];

        // 创建 EGL 上下文
        int[] contextAttribs = {
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
        };
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0);
        if (eglContext == null || eglContext == EGL14.EGL_NO_CONTEXT) {
            throw new IllegalStateException("无法创建 EGL 上下文");
        }

        // 创建 EGL Surface
        int[] surfaceAttribs = {
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
        };
        eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, surfaceAttribs, 0);
        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) {
            throw new RuntimeException("无法创建 EGL 离屏缓冲表面");
        }

        // 设置当前上下文
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw new RuntimeException("无法设置 EGL 上下文为当前上下文");
        }
        GLES20.glViewport(0, 0, width, height);

        // 创建临时纹理
        GLES20.glGenTextures(1, tempTexture, 0);
        if (tempTexture[0] <= 0) {
            throw new IllegalStateException("无法创建 Displaylink 缩放纹理");
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tempTexture[0]);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,  // 修改高度为完整高度
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        // 创建并设置FBO
        GLES20.glGenFramebuffers(1, fbo, 0);
        if (fbo[0] <= 0) {
            throw new IllegalStateException("无法创建 Displaylink 缩放 FBO");
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0]);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, tempTexture[0], 0);

        // 检查FBO状态
        int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Displaylink FBO 创建失败，状态: " + status);
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0]);

        int[] textures = new int[2];
        GLES20.glGenTextures(2, textures, 0);
        portraitInputTextureId = textures[0];
        landscapeInputTextureId = textures[1];
        if (portraitInputTextureId <= 0 || landscapeInputTextureId <= 0) {
            throw new IllegalStateException("无法创建 Displaylink 输入纹理");
        }

        portraitRenderer = new PortraitRenderer(portraitInputTextureId, width, height);
        landscapeRenderer = new LandscapeRenderer(landscapeInputTextureId, width, height, autoScale);

        GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, portraitInputTextureId);

        // 设置纹理参数
        GLES20.glTexParameterf(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameterf(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, landscapeInputTextureId);
        GLES20.glTexParameterf(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameterf(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);


        // 创建SurfaceTexture和Surface
        portraitInputSurfaceTexture = new SurfaceTexture(portraitInputTextureId);
        portraitInputSurfaceTexture.setDefaultBufferSize(height, width);
        portraitInputSurfaceTexture.setOnFrameAvailableListener(portraitRenderer, renderHandler);
        portraitInputSurface = new Surface(portraitInputSurfaceTexture);

        landscapeInputSurfaceTexture = new SurfaceTexture(landscapeInputTextureId);
        landscapeInputSurfaceTexture.setDefaultBufferSize(width, height);
        landscapeInputSurfaceTexture.setOnFrameAvailableListener(landscapeRenderer, renderHandler);
        landscapeInputSurface = new Surface(landscapeInputSurfaceTexture);

        DisplaylinkState displaylinkState = State.displaylinkState;
        VirtualDisplay existingDisplay = displaylinkState.getVirtualDisplay();
        if (existingDisplay != null) {
            try {
                if (existingDisplay.getDisplay() == null) {
                    displaylinkState.stopVirtualDisplay();
                    existingDisplay = null;
                }
            } catch (RuntimeException exception) {
                State.log("检查 Displaylink 虚拟显示器失败: " + exception.getMessage());
                displaylinkState.stopVirtualDisplay();
                existingDisplay = null;
            }
        }
        if (existingDisplay == null && State.getMediaProjection() != null) {
            DisplayMetrics metrics = new DisplayMetrics();
            Display defaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
            if (defaultDisplay == null) {
                throw new IllegalStateException("无法获取主显示器");
            }
            defaultDisplay.getRealMetrics(metrics);
            boolean isLandscape = metrics.widthPixels > metrics.heightPixels;
            if (!autoRotate) {
                isLandscape = true;
            }
            currentSurface = isLandscape ? landscapeInputSurface : portraitInputSurface;
            MediaProjection mediaProjection = State.getMediaProjection();
            if (mediaProjection == null) {
                throw new IllegalStateException("Displaylink 缺少投屏授权");
            }
            VirtualDisplay createdDisplay = mediaProjection.createVirtualDisplay("Displaylink Mirror",
                    isLandscape ? width : height, isLandscape ? height : width,
                    virtualDisplayArgs.dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC,
                    currentSurface, null, displaylinkState.handler);
            if (createdDisplay == null) {
                throw new IllegalStateException("Displaylink 创建虚拟显示器失败");
            }
            try {
                if (createdDisplay.getDisplay() == null) {
                    createdDisplay.release();
                    throw new IllegalStateException("Displaylink 创建虚拟显示器失败");
                }
            } catch (RuntimeException exception) {
                try {
                    createdDisplay.release();
                } catch (RuntimeException ignored) {
                    // The display may already be invalid.
                }
                throw exception;
            }
            displaylinkState.createdVirtualDisplay(createdDisplay);
            ownsVirtualDisplay = true;
            ownedVirtualDisplay = createdDisplay;
            State.clearMediaProjectionIfSame(mediaProjection);
            FloatingButtonService.startForMirror();
            CreateVirtualDisplay.powerOffScreen();
        } else if (existingDisplay != null) {
            DisplayMetrics metrics = new DisplayMetrics();
            Display defaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
            if (defaultDisplay == null) {
                throw new IllegalStateException("无法获取主显示器");
            }
            defaultDisplay.getRealMetrics(metrics);
            boolean isLandscape = metrics.widthPixels > metrics.heightPixels;
            if (!autoRotate) {
                isLandscape = true;
            }
            currentSurface = isLandscape ? landscapeInputSurface : portraitInputSurface;
            if (isLandscape) {
                existingDisplay.resize(width, height, virtualDisplayArgs.dpi);
            } else {
                existingDisplay.resize(height, width, virtualDisplayArgs.dpi);
            }
            displaylinkState.setVirtualDisplaySurface(currentSurface);
            ownsVirtualDisplay = false;
        }
        if (displaylinkState.getVirtualDisplay() == null) {
            throw new IllegalStateException("Displaylink 没有可用的虚拟显示器");
        }
        if (displaylinkState.getVirtualDisplay().getDisplay() == null) {
            throw new IllegalStateException("Displaylink 虚拟显示器已失效");
        }
        virtualDisplayId = displaylinkState.getVirtualDisplay().getDisplay().getDisplayId();
    }

    private static class DisplaylinkSender {
        private final DisplaylinkState displaylinkState;
        private final int width;
        private final int height;
        private volatile ByteBuffer[] buffers;
        private int buffersIndex;

        public DisplaylinkSender(int width, int height) {
            this.width = width;
            this.height = height;
            long bufferSize = (long) width * height * 4L;
            if (bufferSize <= 0 || bufferSize > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Displaylink 帧缓冲尺寸过大");
            }
            buffers = new ByteBuffer[] {
                    ByteBuffer.allocateDirect((int) bufferSize),
                    ByteBuffer.allocateDirect((int) bufferSize),
                    ByteBuffer.allocateDirect((int) bufferSize),
            };
            displaylinkState = State.displaylinkState;
        }

        public void postFrame() {
            ByteBuffer[] currentBuffers = buffers;
            if (currentBuffers == null || displaylinkState == null) {
                return;
            }
            NativeDriver driver = displaylinkState.nativeDriver;
            long currentEncoderId = displaylinkState.encoderId;
            if (driver == null || currentEncoderId == 0) {
                return;
            }
            GLES20.glFinish();
            ByteBuffer buffer = currentBuffers[buffersIndex % currentBuffers.length];
            buffer.position(0);
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer);
            buffer.rewind();
            int resultCode = driver.postFrame(currentEncoderId, buffer);
            boolean buffered = resultCode != 1 && resultCode != -2;
            if (buffered) {
                buffersIndex = (buffersIndex + 1) % currentBuffers.length;
            }
        }

        public void release() {
            buffers = null;
        }
    }

    private static class PortraitRenderer implements SurfaceTexture.OnFrameAvailableListener {
        private final ExternalTextureRenderer externalTextureRenderer;
        private final DisplaylinkSender displaylinkSender;
        protected float[] portraitMvpMatrix;
        private volatile boolean released;

        public PortraitRenderer(int inputTextureId, int width, int height) {
            this.externalTextureRenderer = new ExternalTextureRenderer(inputTextureId, true);
            this.displaylinkSender = new DisplaylinkSender(width, height);
            portraitMvpMatrix = new float[16];
            android.opengl.Matrix.setIdentityM(portraitMvpMatrix, 0);
            android.opengl.Matrix.scaleM(portraitMvpMatrix, 0, 1, 1, 1.0f);
            android.opengl.Matrix.setRotateM(portraitMvpMatrix, 0, 270, 0, 0, 1.0f);
        }

        @Override
        public void onFrameAvailable(SurfaceTexture surfaceTexture) {
            if (released) {
                return;
            }
            try {
                surfaceTexture.updateTexImage();
                this.externalTextureRenderer.renderFrame(portraitMvpMatrix);
                displaylinkSender.postFrame();
            } catch (RuntimeException e) {
                android.util.Log.e("ListenOpenglAndPostFrame", "failed to handle frame", e);
            }
        }

        public void release() {
            if (released) {
                return;
            }
            released = true;
            try {
                displaylinkSender.release();
            } finally {
                this.externalTextureRenderer.release();
            }
        }
    }

    private static class LandscapeRenderer implements SurfaceTexture.OnFrameAvailableListener {
        private final ExternalTextureRenderer externalTextureRenderer;
        private final boolean autoScale;
        private final LandscapeAutoScaler landscapeAutoScaler;
        private final DisplaylinkSender displaylinkSender;
        private volatile boolean released;

        public LandscapeRenderer(int inputTextureId, int width, int height, boolean autoScale) {
            this.externalTextureRenderer = new ExternalTextureRenderer(inputTextureId, true);
            this.autoScale = autoScale;
            this.landscapeAutoScaler = new LandscapeAutoScaler(externalTextureRenderer, width, height, 0);
            this.displaylinkSender = new DisplaylinkSender(width, height);
        }

        @Override
        public void onFrameAvailable(SurfaceTexture surfaceTexture) {
            if (released) {
                return;
            }
            try {
                surfaceTexture.updateTexImage();
                externalTextureRenderer.renderFrame(landscapeAutoScaler.landscapeMvpMatrix);
                displaylinkSender.postFrame();
                if (autoScale) {
                    landscapeAutoScaler.onFrame();
                }
            } catch (RuntimeException e) {
                android.util.Log.e("ListenOpenglAndPostFrame", "failed to handle frame", e);
            }
        }

        public void release() {
            if (released) {
                return;
            }
            released = true;
            try {
                displaylinkSender.release();
            } finally {
                this.externalTextureRenderer.release();
            }
        }
    }
}
