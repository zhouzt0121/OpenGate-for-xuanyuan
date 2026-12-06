package cn.opengatelab.camera;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import android.os.Build;
import android.util.Rational;

/** Locally measured sensor-table discontinuity; never represents a measured CCT. */
final class WhiteBalanceSmoother {
 static boolean applies(boolean manual,int kelvin,String physical,CameraCharacteristics caps){
  return manual&&kelvin>=2800&&kelvin<=2900&&("2".equals(physical)||"4".equals(physical))
   &&"pandora".equals(Build.DEVICE)&&"OS4.0.6.0.XBLCNXM".equals(Build.VERSION.INCREMENTAL)
   &&Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(caps.get(CameraCharacteristics.LENS_FACING));
 }
 static boolean apply(CaptureRequest.Builder request,boolean manual,int kelvin,String physical,CameraCharacteristics caps,boolean hdr){
  if(!applies(manual,kelvin,physical,caps))return false;
  boolean tele="4".equals(physical);float t=(kelvin-2800)/100f;
  float lowR=tele?1.265625f:1.429688f,highR=tele?1.522461f:1.75f;
  float lowB=tele?2.193359f:2.964844f,highB=tele?1.896484f:2.256836f;
  int[] coefficients=tele?(hdr?new int[]{153,33,-58,2,171,-46,6,-131,253}:new int[]{229,-84,-17,-31,142,17,-20,-124,272}):(hdr?new int[]{113,8,7,3,111,14,7,-74,195}:new int[]{226,-126,28,-6,108,26,8,-105,225});
  Rational[] matrix=new Rational[9];for(int i=0;i<9;i++)matrix[i]=new Rational(coefficients[i],128);
  request.set(new CaptureRequest.Key<Integer>("android.colorCorrection.colorTemperature",Integer.class),null);
  request.set(CaptureRequest.COLOR_CORRECTION_MODE,CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX);
  request.set(CaptureRequest.COLOR_CORRECTION_GAINS,new RggbChannelVector(lowR+(highR-lowR)*t,1f,1f,lowB+(highB-lowB)*t));
  request.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM,new ColorSpaceTransform(matrix));return true;
 }
}
