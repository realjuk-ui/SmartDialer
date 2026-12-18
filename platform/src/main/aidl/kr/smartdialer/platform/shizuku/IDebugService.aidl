package kr.smartdialer.platform.shizuku;
import android.os.ParcelFileDescriptor;
import android.os.Bundle;
interface IDebugService {
    String readState() = 1;
    String writeSetting(String key, boolean enabled) = 2;
    String startRecording(in ParcelFileDescriptor output) = 3;
    String stopRecording() = 4;
    String imsConfig(int subId, boolean apply) = 5;
    String imsRegistration(int subId) = 6;
    Bundle imsOptions(int subId, in Bundle changes, boolean apply) = 7;
    void adoptImsPermissions() = 8;
    void dropImsPermissions() = 9;
    boolean grantAutomationPermission() = 10;
    boolean recordingActive() = 11;
    String volteStatus(int subId) = 12;
    String startRecordingWithQuality(in ParcelFileDescriptor output, String quality) = 15;
    void destroy() = 16777114;
}
