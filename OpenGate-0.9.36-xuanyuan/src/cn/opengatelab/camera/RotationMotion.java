package cn.opengatelab.camera;

/** Clock-driven, shortest-arc motion. This never changes an encoded frame. */
final class RotationMotion {
    static final long DURATION_MS=320;
    private float from,to;
    private long started;
    private boolean initialized;
    static float normalized(float degrees){float result=degrees%360;return result<0?result+360:result;}
    static float shortest(float from,float to){float delta=normalized(to)-normalized(from);if(delta>180)delta-=360;if(delta< -180)delta+=360;return delta;}
    void snap(int degrees,long now){from=to=normalized(degrees);started=now-DURATION_MS;initialized=true;}
    void target(int degrees,long now){
        float next=normalized(degrees);
        if(!initialized){snap(degrees,now);return;}
        if(Math.abs(shortest(to,next))<.001f)return;
        float current=normalized(value(now)),delta=shortest(current,next);
        from=current;to=current+delta;started=now;
    }
    float value(long now){
        float p=Math.max(0,Math.min(1,(now-started)/(float)DURATION_MS));
        float eased=p*p*(3-2*p);
        return from+(to-from)*eased;
    }
    boolean running(long now){return initialized&&now-started<DURATION_MS&&Math.abs(to-from)>.001f;}
    /** Scale in viewport coordinates, then rotate, then scale source by its aspect. */
    static float[] fit(float degrees,float sourceAspect,float viewportAspect){
        double r=Math.toRadians(degrees),c=Math.abs(Math.cos(r)),s=Math.abs(Math.sin(r));
        double k=Math.min(viewportAspect/(sourceAspect*c+s),1/(sourceAspect*s+c));
        return new float[]{(float)(k/viewportAspect),(float)k};
    }
}
