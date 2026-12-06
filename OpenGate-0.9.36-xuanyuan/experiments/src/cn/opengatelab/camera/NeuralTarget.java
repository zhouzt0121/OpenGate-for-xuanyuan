package cn.opengatelab.camera;
import android.content.Context;import java.io.*;import org.opencv.core.*;import org.opencv.imgproc.Imgproc;import org.opencv.video.*;import org.opencv.dnn.Dnn;

/** Offline NanoTrack inference on the analysis thread; no camera/vendor controls. */
final class NeuralTarget {
 static final class Result {final float x,y,w,h,score;Result(Rect box,float s){x=box.x+box.width*.5f;y=box.y+box.height*.5f;w=box.width;h=box.height;score=s;}}
 private final Context context;private TrackerNano tracker;private final Mat rgba,bgr;private int generation=-1,lastWidth,lastHeight;private String error="";private long frames,totalNanos,maxNanos;
 private static boolean loaded;
 private static synchronized void load(){if(loaded)return;System.loadLibrary("c++_shared");System.loadLibrary("opencv_java4");Core.setNumThreads(2);RecoverySearch.engine=new NativeRecovery();loaded=true;}
 NeuralTarget(Context value){context=value.getApplicationContext();load();rgba=new Mat();bgr=new Mat();}
 private File model(String name)throws Exception{File directory=new File(context.getFilesDir(),"tracking-models");directory.mkdirs();File path=new File(directory,name);if(!path.exists()){try(InputStream input=context.getAssets().open("tracking/"+name);OutputStream output=new FileOutputStream(path)){byte[] buffer=new byte[16384];int count;while((count=input.read(buffer))>0)output.write(buffer,0,count);}}return path;}
 Result observe(byte[] pixels,int width,int height,float x,float y,float w,float h,int token){long start=System.nanoTime();try{if(tracker==null){TrackerNano_Params parameters=new TrackerNano_Params();parameters.set_backbone(model("nanotrack_backbone_sim.onnx").getAbsolutePath());parameters.set_neckhead(model("nanotrack_head_sim.onnx").getAbsolutePath());parameters.set_backend(Dnn.DNN_BACKEND_OPENCV);parameters.set_target(Dnn.DNN_TARGET_CPU);tracker=TrackerNano.create(parameters);}rgba.create(height,width,CvType.CV_8UC4);rgba.put(0,0,pixels);Imgproc.cvtColor(rgba,bgr,Imgproc.COLOR_RGBA2BGR);Core.flip(bgr,bgr,0);if(generation!=token||lastWidth!=width||lastHeight!=height){Rect box=bound(x,y,w,h,width,height);tracker.init(bgr,box);generation=token;lastWidth=width;lastHeight=height;return null;}Rect located=new Rect();if(!tracker.update(bgr,located))return null;float score=tracker.getTrackingScore();if(!Float.isFinite(score)||located.width<8||located.height<8)return null;return new Result(located,score);}catch(Exception ex){error=ex.toString();return null;}finally{long elapsed=System.nanoTime()-start;frames++;totalNanos+=elapsed;maxNanos=Math.max(maxNanos,elapsed);}}
 static Rect bound(float x,float y,float w,float h,int width,int height){int rw=Math.max(8,Math.min(width-2,Math.round(w))),rh=Math.max(8,Math.min(height-2,Math.round(h)));int left=Math.max(0,Math.min(width-rw,Math.round(x-rw/2f))),top=Math.max(0,Math.min(height-rh,Math.round(y-rh/2f)));return new Rect(left,top,rw,rh);}
 void reseed(){generation=-1;}String error(){return error;}long frames(){return frames;}double meanMs(){return frames==0?0:totalNanos/1e6/frames;}double maxMs(){return maxNanos/1e6;}
 void release(){rgba.release();bgr.release();}
}
