package cn.opengatelab.camera;
import android.view.Surface;import org.json.JSONObject;import java.util.function.Consumer;
interface RecordingController {
 void colorSnapshot(java.util.function.Consumer<HdrRouter.ColorFrame> listener);void analysis(HdrRouter.Analysis listener);boolean canSelect(int index);void select(int index);void update(boolean focus);void zoom(float value);void monitorErrors(Consumer<String> listener);void suspendRear();void rear(Surface surface,int angle,Consumer<Boolean> result);void rearRotation(int angle);void primaryVisible(boolean value);void mirrorRear(boolean value);void mirror(boolean value);String failure();JSONObject report();void close();
}
