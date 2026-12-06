package cn.opengatelab.camera;

/** App-local blackout, allowed only after recording and a working rear monitor. */
final class MainScreenPolicy {
    static final long DELAY_MS=5000;
    private boolean enabled,wokenForTake;
    private long began=-1;
    void enabled(boolean value){enabled=value;}
    boolean enabled(){return enabled;}
    void begin(long now){began=now;wokenForTake=false;}
    void stop(){began=-1;wokenForTake=false;}
    void userWake(){wokenForTake=true;}
    /** -1 means stay visible; zero means blank now; positive means wait. */
    long delay(long now,boolean recording,boolean rearReady){
        if(!enabled||!recording||!rearReady||wokenForTake||began<0)return -1;
        return Math.max(0,DELAY_MS-Math.max(0,now-began));
    }
}
