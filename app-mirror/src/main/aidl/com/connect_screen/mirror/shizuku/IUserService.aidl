package com.connect_screen.mirror.shizuku;


interface IUserService {

    void destroy() = 16777114; // Destroy method defined by Shizuku server

    void exit() = 1; // Exit method defined by user

    String fetchLogs() = 2;

    String executeCommand(String command) = 3;

    boolean setScreenPower(int powerMode) = 4;

    boolean blankInternalDisplay(IBinder owner) = 12;
    boolean isPanelBlank() = 13;

    void stopListenVolumeKey() = 6;
}
