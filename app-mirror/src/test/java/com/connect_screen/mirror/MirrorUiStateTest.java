package com.connect_screen.mirror;

import org.junit.Test;
import static org.junit.Assert.*;

public class MirrorUiStateTest {
    @Test public void permissionCanBeRetriedFromSettings() {
        MirrorUiState state = MirrorUiState.waitingForPermission();
        assertEquals(MirrorUiState.Status.WAITING_PERMISSION, state.getStatus());
        assertTrue(state.isSettingsVisible());
        assertFalse(state.isScreenOffVisible());
    }
    @Test public void connectedScreenKeepsSettingsAccessible() {
        MirrorUiState state = MirrorUiState.active(false, false, false);
        assertTrue(state.isSettingsVisible());
        assertFalse(state.isScreenOffVisible());
        assertFalse(state.isTouchScreenVisible());
        assertFalse(state.isSwitchModeVisible());
    }
    @Test public void screenOffRequiresShizuku() {
        assertTrue(MirrorUiState.active(false, true, false).isScreenOffVisible());
        assertFalse(MirrorUiState.active(false, false, false).isScreenOffVisible());
    }
    @Test public void singleAppControlsMatchInputPreference() {
        MirrorUiState state = MirrorUiState.active(true, true, true);
        assertTrue(state.isTouchScreenVisible());
        assertTrue(state.isSwitchModeVisible());
        assertEquals("触摸屏", state.getTouchScreenLabel());
        assertEquals("触控板", MirrorUiState.active(true, true, false).getTouchScreenLabel());
    }
    @Test public void idleDoesNotOfferUnavailableControls() {
        MirrorUiState state = MirrorUiState.idle("等待连接");
        assertEquals(MirrorUiState.Status.IDLE, state.getStatus());
        assertFalse(state.isScreenOffVisible());
        assertFalse(state.isTouchScreenVisible());
        assertFalse(state.isSwitchModeVisible());
    }
    @Test public void errorsAlwaysExplainTheFailure() {
        assertEquals("发生未知错误。", MirrorUiState.error(null).getMessage());
        assertEquals("发生未知错误。", MirrorUiState.error("  ").getMessage());
        assertEquals("连接失败", MirrorUiState.error("连接失败").getMessage());
        assertTrue(MirrorUiState.error("连接失败").isSettingsVisible());
    }
}