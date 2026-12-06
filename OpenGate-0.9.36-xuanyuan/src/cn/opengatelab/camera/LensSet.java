package cn.opengatelab.camera;

import android.hardware.camera2.*;
import android.util.Range;
import android.util.SizeF;
import java.util.*;

/** Rear lens roles resolved from the running device's Camera2 metadata.
 *  Roles are ordered by 35 mm equivalent focal length, so the same UI works
 *  for three-lens and four-lens Xiaomi rear modules without a codename table. */
final class LensSet {
  static final int ULTRA=0,MAIN=1,TELE=2,PERI=3;
  private static final String[] NAMES={"超广角","主摄","长焦","潜望长焦"};
  private static final String[] SHORT={"超广角","主摄","长焦","潜望"};
  private static final String[] KEYS={"ultra","main","tele","peri"};
  private static final LinkedHashMap<Integer,String> IDS=new LinkedHashMap<>();
  private static final HashMap<String,Integer> ROLES=new HashMap<>();
  private static final HashMap<String,Float> MM=new HashMap<>();
  private static float[] nativeRatios={1f};
  private static float mainMm=0f,low=.7f,high=10f;
  private LensSet(){}

  static synchronized void resolve(CameraManager manager,String logicalId){
  try{
   CameraCharacteristics logical=manager.getCameraCharacteristics(logicalId);
   ArrayList<String> candidates=new ArrayList<>();
   for(String id:logical.getPhysicalCameraIds())addCandidate(manager,candidates,id);
   if(candidates.size()<3)for(String id:manager.getCameraIdList())if(!id.equals(logicalId)&&!"1".equals(id))try{CameraCharacteristics c=manager.getCameraCharacteristics(id);if(Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(c.get(CameraCharacteristics.LENS_FACING)))addCandidate(manager,candidates,id);}catch(Exception ignored){}
   candidates.sort((a,b)->Float.compare(equivalent(manager,a),equivalent(manager,b)));
   LinkedHashMap<Integer,String> ids=new LinkedHashMap<>();
   HashMap<String,Float> mm=new HashMap<>();
   if(candidates.size()>=1)put(ids,mm,ULTRA,candidates.get(0),equivalent(manager,candidates.get(0)));
   if(candidates.size()>=2)put(ids,mm,MAIN,candidates.get(1),equivalent(manager,candidates.get(1)));
   if(candidates.size()>=3)put(ids,mm,TELE,candidates.get(2),equivalent(manager,candidates.get(2)));
   if(candidates.size()>=4)put(ids,mm,PERI,candidates.get(3),equivalent(manager,candidates.get(3)));
   if(!ids.isEmpty()){
    mainMm=mm.containsKey(KEYS[MAIN])?mm.get(KEYS[MAIN]):0f;
    IDS.clear();ROLES.clear();MM.clear();IDS.putAll(ids);MM.putAll(mm);
    for(Map.Entry<Integer,String> e:ids.entrySet())ROLES.put(e.getValue(),e.getKey());
    float[] ratios=new float[ids.size()+1];ratios[0]=1f;int index=1;for(int role:ids.keySet())ratios[index++]=ratio(role);nativeRatios=ratios;
   }
   Range<Float> zoom=logical.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
   if(zoom!=null){low=zoom.getLower();high=Math.min(10f,zoom.getUpper());}
   else if(IDS.containsKey(ULTRA)){low=ratio(ULTRA);high=10f;}
  }catch(Exception ignored){}
 }
 private static void put(LinkedHashMap<Integer,String> ids,HashMap<String,Float> mm,int role,String id,float eq){ids.put(role,id);mm.put(KEYS[role],eq);}
 private static void addCandidate(CameraManager manager,ArrayList<String> candidates,String id){if(candidates.contains(id))return;float mm=equivalent(manager,id);if(mm>=5f&&mm<=400f)candidates.add(id);}
 @SuppressWarnings({"unchecked","rawtypes"})
 private static float equivalent(CameraManager manager,String id){
  try{
   CameraCharacteristics c=manager.getCameraCharacteristics(id);
   for(CameraCharacteristics.Key<?> key:c.getKeys())if("com.xiaomi.sensor.info.focalLength35mm".equals(key.getName()))return (float)CameraFacts.number(c.get((CameraCharacteristics.Key)key));
   float[] focal=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
   SizeF sensor=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
   if(focal!=null&&focal.length>0&&sensor!=null&&sensor.getWidth()>0&&sensor.getHeight()>0)return (float)(focal[0]*43.2666153/Math.hypot(sensor.getWidth(),sensor.getHeight()));
  }catch(Exception ignored){}
  return 0;
 }

 static String id(int role){return IDS.get(role);}
 static int role(String id){Integer role=id==null?null:ROLES.get(id);return role==null?-1:role;}
 static boolean isRear(String id){return role(id)>=0;}
 static boolean isMain(String id){return role(id)==MAIN;}
 static int count(){return IDS.size();}
 static Set<Integer> roles(){return IDS.keySet();}
 static String key(int role){return role>=0&&role<KEYS.length?KEYS[role]:"";}
 static String key(String id){int role=role(id);return role<0?"":KEYS[role];}
 static String nameOf(String id){int role=role(id);return role<0?"后摄":NAMES[role];}
 static String shortName(String id){int role=role(id);return role<0?"":SHORT[role];}
 static float ratio(int role){Float mm=MM.get(key(role));return mm==null||mainMm<=0?1f:mm/mainMm;}
 static float minZoom(){return Math.max(.5f,Math.min(1f,low));}
 static float maxZoom(){return Math.max(1f,Math.min(10f,high));}
 static String label(int role){
  if(!IDS.containsKey(role))return "";
  StringBuilder text=new StringBuilder(NAMES[role]).append(" · ").append(ratioLabel(ratio(role))).append("倍");
  Float mm=MM.get(key(role));
  if(mm!=null&&mm>0)text.append(" / ").append(Math.round(mm)).append("mm");
  return text.toString();
 }
 static float[] nativeRatios(){
  return nativeRatios;
 }
 static boolean isNative(float value){for(float r:nativeRatios)if(Math.abs(value-r)<.051f)return true;return false;}
 static String ratioLabel(float value){
  String text=String.format(Locale.US,"%.1f",value);
  if(text.endsWith(".0"))text=text.substring(0,text.length()-2);
  return text;
 }
 static String zoomSummary(){return ratioLabel(minZoom())+"–"+ratioLabel(maxZoom());}
}
