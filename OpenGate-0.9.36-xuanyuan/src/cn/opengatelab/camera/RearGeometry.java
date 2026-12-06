package cn.opengatelab.camera;

/** Maps a touch in the fitted rear monitor into the active sensor crop. */
final class RearGeometry {
    static float[] coverage(float sourceAspect,float viewportAspect,int rotation,int viewingAngle,boolean mirror){
        int effective=mirror?2*viewingAngle-rotation:rotation;double r=Math.toRadians(effective),c=Math.abs(Math.cos(r)),s=Math.abs(Math.sin(r));float[] scale=RotationMotion.fit(effective,sourceAspect,viewportAspect);return new float[]{(float)(scale[0]*(sourceAspect*c+s)),(float)(scale[1]*(sourceAspect*s+c))};
    }
    /** Match the rear preview position measured from the system camera reference. */
    static float horizontalShift(float coverageX){return Math.min(59f/904f,Math.max(0f,(1-coverageX)/2));}
    static float rightMargin(float coverageX){return Math.max(0f,(1-coverageX)/2-horizontalShift(coverageX));}
    static float[] sensorPoint(float x,float y,float sourceAspect,float viewportAspect,int rotation,int viewingAngle,boolean mirror){
        if(sourceAspect<=0||viewportAspect<=0)return null;
        float[] coverage=coverage(sourceAspect,viewportAspect,rotation,viewingAngle,mirror);
        float coverageX=coverage[0],coverageY=coverage[1];
        if(coverageX<=0||coverageY<=0)return null;
        float u=(x-(1-coverageX)/2-horizontalShift(coverageX))/coverageX,v=(y-(1-coverageY)/2)/coverageY;
        if(u<0||u>1||v<0||v>1)return null;
        float[] sensor=OrientationMath.sensorPoint(u,v,rotation,false);
        if(mirror){if(((viewingAngle+360)%180)==0)sensor[0]=1-sensor[0];else sensor[1]=1-sensor[1];}
        return sensor;
    }
}
