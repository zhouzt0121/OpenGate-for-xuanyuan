package cn.opengatelab.camera;
import android.hardware.camera2.params.MeteringRectangle;
final class CameraControls {
        boolean exposure,focus,wbLock,singleAf,manualWb;
        int kelvin;long exposureNs;
 int wbPreset=1;
 boolean stabilize=true;
        int iso,shutter,awb,ev,metering;float meterX,meterY;
        float diopters;
        MeteringRectangle region;
    }
