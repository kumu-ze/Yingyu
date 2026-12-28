package com.connect_screen.mirror;

/** Immutable presentation state for the mirror home screen. */
public final class MirrorUiState {
    public enum Status {
        IDLE,
        WAITING_PERMISSION,
        ACTIVE,
        ERROR
    }

    private final Status status;
    private final String statusLabel;
    private final String message;
    private final boolean settingsVisible;
    private final boolean screenOffVisible;
    private final boolean touchScreenVisible;
    private final boolean switchModeVisible;
    private final String touchScreenLabel;

    private MirrorUiState(Status status, String statusLabel, String message,
                          boolean settingsVisible, boolean screenOffVisible,
                          boolean touchScreenVisible, boolean switchModeVisible,
                          String touchScreenLabel) {
        this.status = status;
        this.statusLabel = statusLabel;
        this.message = message;
        this.settingsVisible = settingsVisible;
        this.screenOffVisible = screenOffVisible;
        this.touchScreenVisible = touchScreenVisible;
        this.switchModeVisible = switchModeVisible;
        this.touchScreenLabel = touchScreenLabel;
    }

    public static MirrorUiState waitingForPermission() {
        return new MirrorUiState(
                Status.WAITING_PERMISSION,
                "等待授权",
                "镜像同屏需要系统录屏授权。",
                true,
                false,
                false,
                false,
                "触控板");
    }

    public static MirrorUiState idle(String message) {
        return new MirrorUiState(
                Status.IDLE,
                "等待连接",
                message,
                true,
                false,
                false,
                false,
                "触控板");
    }

    public static MirrorUiState active(boolean singleAppMode, boolean hasShizuku,
                                       boolean useTouchscreen) {
        return new MirrorUiState(
                Status.ACTIVE,
                singleAppMode ? "异屏运行中" : "镜像投屏中",
                singleAppMode ? "副屏独立运行，主屏可继续使用。" : "主屏画面已同步至外屏。",
                true,
                hasShizuku || singleAppMode,
                singleAppMode,
                singleAppMode,
                useTouchscreen ? "触摸屏" : "触控板");
    }

    public static MirrorUiState error(String message) {
        return new MirrorUiState(
                Status.ERROR,
                "需要处理",
                message == null || message.trim().isEmpty() ? "发生未知错误。" : message,
                true,
                false,
                false,
                false,
                "触控板");
    }

    public Status getStatus() {
        return status;
    }

    public String getStatusLabel() {
        return statusLabel;
    }

    public String getMessage() {
        return message;
    }

    public boolean isSettingsVisible() {
        return settingsVisible;
    }

    public boolean isScreenOffVisible() {
        return screenOffVisible;
    }

    public boolean isTouchScreenVisible() {
        return touchScreenVisible;
    }

    public boolean isSwitchModeVisible() {
        return switchModeVisible;
    }

    public String getTouchScreenLabel() {
        return touchScreenLabel;
    }
}
