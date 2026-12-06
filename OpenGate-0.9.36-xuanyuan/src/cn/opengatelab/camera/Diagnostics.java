package cn.opengatelab.camera;
import android.content.Context;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
final class Diagnostics {
 private static volatile long enabledUntil;
 private static final ArrayDeque<String> events=new ArrayDeque<>();
 private static final HashMap<String,String> snapshots=new HashMap<>();
 private static Handler writer;private static boolean queued;
 static void enableFor(long milliseconds){enabledUntil=milliseconds<=0?0:SystemClock.uptimeMillis()+milliseconds;}
 private static void schedule(Context context){
  if(queued)return;
  if(writer==null){HandlerThread thread=new HandlerThread("Diagnostics-IO",android.os.Process.THREAD_PRIORITY_BACKGROUND);thread.start();writer=new Handler(thread.getLooper());}
  queued=true;Context app=context.getApplicationContext();writer.post(()->drain(app));
 }
 static synchronized void event(Context c,String text){
  if(events.size()>=128)events.removeFirst();
  events.addLast(System.currentTimeMillis()+" "+(text.length()>2048?text.substring(0,2048):text)+"\n");schedule(c);
 }
 private static synchronized void snapshot(Context c,String name,String text){snapshots.put(name,text);schedule(c);}
 private static void drain(Context c){
  ArrayList<String> lines;HashMap<String,String> pending;
  synchronized(Diagnostics.class){lines=new ArrayList<>(events);events.clear();pending=new HashMap<>(snapshots);snapshots.clear();queued=false;}
  File folder=c.getExternalFilesDir(null);if(folder==null)return;
  try{File log=new File(folder,"lifecycle.txt"),previous=new File(folder,"lifecycle.previous.txt");
   for(String line:lines){byte[] bytes=line.getBytes(StandardCharsets.UTF_8);if(log.length()+bytes.length>131072){if(previous.exists()&&!previous.delete())continue;if(log.exists()&&!log.renameTo(previous))continue;}try(FileOutputStream out=new FileOutputStream(log,true)){out.write(bytes);}}
  }catch(Exception ignored){}
  for(Map.Entry<String,String> entry:pending.entrySet()){
   android.util.AtomicFile file=new android.util.AtomicFile(new File(folder,entry.getKey()));FileOutputStream out=null;
   try{out=file.startWrite();out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}catch(Exception error){if(out!=null)file.failWrite(out);}
  }
 }
 static void state(Context c,boolean busy,boolean recording,boolean ready,String camera,int fps){try{
  org.json.JSONObject state=new org.json.JSONObject();state.put("pid",android.os.Process.myPid());state.put("busy",busy);state.put("recording",recording);state.put("previewReady",ready);state.put("camera",camera);state.put("fps",fps);
  MainActivity owner=MainActivity.current.get();if(owner!=null){state.put("rearWanted",owner.rearRequested());state.put("rearActive",owner.rearMonitorActive());owner.appendDisplayState(state);}
  state.put("uptimeMs",SystemClock.uptimeMillis());state.put("diagnosticsEnabled",SystemClock.uptimeMillis()<enabledUntil);snapshot(c,"state.json",state.toString());
 }catch(Exception ignored){}}
 static void telemetry(Context c,org.json.JSONObject value){if(SystemClock.uptimeMillis()<enabledUntil)snapshot(c,"telemetry.json",value.toString());}
 @SuppressWarnings({"rawtypes","unchecked"}) static org.json.JSONObject metadata(android.hardware.camera2.CameraMetadata data){org.json.JSONObject j=new org.json.JSONObject();try{java.util.List keys=data instanceof android.hardware.camera2.CaptureRequest?((android.hardware.camera2.CaptureRequest)data).getKeys():((android.hardware.camera2.CaptureResult)data).getKeys();for(Object key:keys){String name=key instanceof android.hardware.camera2.CaptureRequest.Key?((android.hardware.camera2.CaptureRequest.Key)key).getName():((android.hardware.camera2.CaptureResult.Key)key).getName();if(!(data instanceof android.hardware.camera2.CaptureRequest)&&!name.matches("(?i).*(color|tone|hdr|dynamic|saturat|current_mode|binning|lofic|sensormode|sensor_meta_data).*"))continue;try{Object value=data instanceof android.hardware.camera2.CaptureRequest?((android.hardware.camera2.CaptureRequest)data).get((android.hardware.camera2.CaptureRequest.Key)key):((android.hardware.camera2.CaptureResult)data).get((android.hardware.camera2.CaptureResult.Key)key);if(value!=null&&value.getClass().isArray()){org.json.JSONArray array=new org.json.JSONArray();for(int n=0;n<Math.min(java.lang.reflect.Array.getLength(value),256);n++)array.put(String.valueOf(java.lang.reflect.Array.get(value,n)));j.put(name,array);}else j.put(name,String.valueOf(value));}catch(Exception ignored){}}}catch(Exception ignored){}return j;}
}
