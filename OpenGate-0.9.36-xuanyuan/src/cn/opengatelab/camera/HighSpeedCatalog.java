package cn.opengatelab.camera;
import android.hardware.camera2.*;import android.hardware.camera2.params.StreamConfigurationMap;import android.os.Build;import android.util.*;
final class HighSpeedCatalog {
 static boolean advertised(CameraCharacteristics caps,Size size){try{StreamConfigurationMap map=caps.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);boolean listed=false;for(Size s:map.getHighSpeedVideoSizes())if(size.equals(s)){listed=true;break;}if(!listed)return false;android.util.Range<Integer>[] ranges=map.getHighSpeedVideoFpsRangesFor(size);if(ranges==null||ranges.length==0)return true;for(android.util.Range<Integer> r:ranges)if(r.getLower()<=120&&r.getUpper()>=120)return true;}catch(Exception ignored){}return false;}
 // Xiaomi HALs often keep the 120 target in a vendor key instead of the high-speed range table.
 static boolean targetFps(CameraCharacteristics caps,int fps){try{Range<Integer>[] ranges=caps.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);if(ranges!=null)for(Range<Integer> r:ranges)if(r.getLower()<=fps&&r.getUpper()>=fps)return true;}catch(Exception ignored){}return false;}
 static boolean verified(String id,Size size){if(!"pandora".equals(Build.DEVICE)||!"OS4.0.5.0.XBLCNXM".equals(Build.VERSION.INCREMENTAL))return false;return ("1".equals(id)&&size.equals(new Size(1920,1080)))||"2".equals(id)&&(size.equals(new Size(3840,2160))||size.equals(new Size(1920,1080)));}
}
