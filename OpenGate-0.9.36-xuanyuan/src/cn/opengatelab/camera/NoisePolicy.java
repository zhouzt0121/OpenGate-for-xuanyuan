package cn.opengatelab.camera;

/** Each fixed rear lens keeps its own opt-in. Logical zoom never blends temporal history across lenses. */
final class NoisePolicy {
 static boolean eligible(boolean rear,boolean continuous,int lofic,int fps,String lens){return rear&&continuous&&lofic!=1&&fps<=30&&LensSet.isRear(lens);}
 static boolean selected(boolean rear,String lens,boolean main,boolean ultra,boolean tele){
 int role=LensSet.role(lens);
 return rear&&(role==LensSet.MAIN?main:role==LensSet.ULTRA?ultra:(role==LensSet.TELE||role==LensSet.PERI)&&tele);
 }
}
