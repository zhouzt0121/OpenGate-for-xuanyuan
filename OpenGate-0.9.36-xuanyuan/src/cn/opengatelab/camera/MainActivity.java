package cn.opengatelab.camera;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.hardware.display.DisplayManager;
import android.media.*;
import android.net.Uri;
import android.database.Cursor;
import android.content.ContentUris;
import android.os.*;
import android.provider.MediaStore;
import android.util.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
/** Video only. Direct camera/encoder/display surfaces; no postprocessing or fake HDR. */
public class MainActivity extends Activity {
    private CameraManager manager;
    private CameraDevice camera;
    private CameraCharacteristics chars,logicalChars,controlChars;
    private CameraFacts facts;
    private final HashMap<String,CameraFacts> lensFacts=new HashMap<>();
    private final IdentityHashMap<CameraCharacteristics,CameraFacts> capabilityFacts=new IdentityHashMap<>();
    private String physicalId="",rearLens="";
    private volatile float zoom=1f;
    private volatile long zoomRequestedAt,zoomAppliedAfterMs=-1;
    private volatile float zoomRequestedValue=1f;
    private float zoomTarget=1f,rearZoom=1f;
    private JSONArray lensEvents=new JSONArray();
    private volatile String lastPhysical="";
    private CameraCaptureSession session;
    private CaptureRequest.Builder repeating;
    private Handler worker;
    private final Handler main=new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private View blackCover;
    private final MainScreenPolicy screenPolicy=new MainScreenPolicy();
    private volatile boolean mainBlack;
    private float savedScreenBrightness=-1,savedButtonBrightness=-1;
    private final ArrayList<JSONObject> mainScreenEvents=new ArrayList<>();
    private final Runnable screenCheck=()->refreshScreenPolicy();
    private SurfaceView viewfinder;private volatile int previewSurfaceVersion;private long previewSurfaceChangedAt;private int previewSurfaceRetries;private int sessionTimeouts;private long lastOpenAt;
    private final Runnable previewBuildCheck=()->maybeBuildSession();private final Runnable sessionWatchdog=this::watchSession;
    /** 小米 HAL 在物理流会话关闭后立刻重开时可能永远不回 onOpened；3 秒兜底重试一次，避免 busy 永远占住界面。 */
    private final Runnable openWatchdog=this::openWatch;
    /** 会话建立成功但物理流彻底不出帧时，界面会看起来卡死；这里按 2.5 秒无新帧自愈一次。 */
    private final Runnable frameWatchdog=this::checkFrames;
    private final Runnable rearAttachCheck=()->attachRearMonitor();
    private RecordingController dual;private HdrRouter previewRouter;
    private boolean orientationLocked;private int orientationAtStart;private int gripQuarter,diagnosticGrip=-1,lastGripDegrees=-1;private OrientationEventListener gripListener;private final RotationMotion uiMotion=new RotationMotion();
    private volatile boolean histogramEnabled;private volatile int zebraPercent;private volatile boolean exposureAnalysisPending;
    private volatile long lastExposureAnalysisAt;private volatile ExposureAssist.Histogram exposureHistogram;private volatile int histogramSource=-1;
    private boolean softwareNoiseReduction,softwareNoiseUltra,softwareNoiseTele;private boolean frontMirror,rearMirror=true,grid=true;
    private volatile boolean rearCaptureMirror;
    private PrompterSession prompter;
    private PrompterPanel prompterPanel;
    private AlertDialog prompterSettings;
    private boolean prompterMode;
    private volatile float prompterProgress;
    private android.animation.ValueAnimator prompterLayoutAnimator;
    private boolean diagnosticSolo,diagnosticFullPreview,probingHighSpeed;
    boolean frontMirrored(){
        return activeIndex()==1&&frontMirror&&fps<120;
    }
    int activeIndex(){
        return "1".equals(cameraId)?1:0;
    }
    private CameraHud hud;
    private RearPreviewActivity rear;
    private boolean rearLaunching, frontResumed;private volatile boolean rearRendering;
    static java.lang.ref.WeakReference<MainActivity> current=new java.lang.ref.WeakReference<>(null);
    private static boolean rearSessionWanted;
    private volatile boolean resumed, busy, recording;private boolean wantRear;
    private final CameraWorker cameraWorker=new CameraWorker();
    private void setRearWanted(boolean value){wantRear=value;rearSessionWanted=value;}
    private int cameraGeneration,sessionGeneration,pendingGeneration=-1;
    private String openKey="";private int openRetries;private volatile long lastFrameAt;private int frameStalls;private boolean safeRebuild;private String lastZoomLog="";private boolean gearShown;private boolean frontEisBlocked;private float capsuleZoom;
    private String cameraId="0",message="正在读取相机…",failure="";
    private Size videoSize=new Size(4096,3072),previewSize=new Size(1280,960),rearPreviewSize=new Size(640,480);
    private int fps=30,dynamic=VideoEncoder.DOLBY;
    private String diagnosticToken="";private int rearDynamic=VideoEncoder.DOLBY;private int bitrateTier=0,meteringMode;private float meterX=.5f,meterY=.5f;private int[] bitrateChoices;private String bitrateChoiceKey="";private int loficMode=-1;private LoficControl loficControl;
    private int rearRotationOverride=-1;
    private android.content.SharedPreferences preferences;
    private long dynamicProfile=DynamicRangeProfiles.STANDARD;
    private boolean manualExposure,manualFocus,whiteBalanceLock,manualWhiteBalance;
    private boolean stabilization=true;
 private int kelvin=5000,wbPreset=1;private long shutterNs=20000000L;
    private final Object controlLock=new Object();private CameraControls pendingControls;private boolean controlQueued;
    private int iso=100,shutter=50,awb=CaptureRequest.CONTROL_AWB_MODE_AUTO,exposureCompensation;
    private float focusDiopters;
    private MeteringRectangle focusRegion;private float rearFocusX=Float.NaN,rearFocusY=Float.NaN;
    private boolean singleAf;
    private long started;
    private VideoEncoder encoder;
    private ParcelFileDescriptor outputFd;
    private Uri pendingVideo;
    private String baseName;
    private JSONObject clipReport;
    private volatile JSONObject lastResult=new JSONObject();private volatile TotalCaptureResult latestNative;
    private volatile int captureFrames;
    private long firstTimestamp,lastTimestamp,lastTelemetryWrite,lastMetadataDraw;
    private volatile FrameMeter captureMeter=new FrameMeter(30);
    private final ArrayList<Size> sizes=new ArrayList<>();
    private final DisplayManager.DisplayListener displayListener=new DisplayManager.DisplayListener(){
        public void onDisplayAdded(int id){
            refreshHud();
        }
        public void onDisplayRemoved(int id){
            if(rear!=null&&rear.getDisplay().getDisplayId()==id){
                setRearWanted(false);
                detachRearMonitor(()->dismissRear());
                refreshHud();
            }
        }
        public void onDisplayChanged(int id){
            if(getDisplay()!=null&&id==getDisplay().getDisplayId())syncPresentation();
            if(rear!=null&&id==rear.getDisplay().getDisplayId()){int angle=rearPreviewRotation(rear.getDisplay());if(dual!=null)dual.rearRotation(angle);else if(previewRouter!=null)previewRouter.orientation(imageRotation(),angle);}
            refreshHud();
        }
    }
    ;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::returnToDesktop);
        analysisThread=new HandlerThread("Exposure-Analysis");analysisThread.start();analysisWorker=new Handler(analysisThread.getLooper());
        preferences=getSharedPreferences("video-controls",MODE_PRIVATE);
        if(preferences.contains("sound")||preferences.contains("saveOriginalAudio"))preferences.edit().remove("sound").remove("saveOriginalAudio").apply();
        screenPolicy.enabled(preferences.getBoolean("autoMainBlack",false));
        cameraId=preferences.getString("camera","0");
        histogramEnabled=preferences.getBoolean("histogramEnabled",false);zebraPercent=preferences.getInt("zebraPercent",0);if(zebraPercent!=0&&zebraPercent!=75&&zebraPercent!=90&&zebraPercent!=95&&zebraPercent!=100)zebraPercent=0;
        bitrateTier=preferences.getInt("bitrateTier",0);meteringMode=preferences.getInt("meteringMode",0);meterX=preferences.getFloat("meterX",.5f);meterY=preferences.getFloat("meterY",.5f);
        fps=preferences.getInt("fps",30);if(fps!=24&&fps!=30&&fps!=60)fps=30;loficMode=0;
        dynamic=preferences.getInt("dynamic",VideoEncoder.DOLBY);rearDynamic=preferences.getInt("rearDynamic",dynamic);
        // Retire the standalone HLG choice; Dolby still uses HLG10 capture.
        if(rearDynamic==VideoEncoder.HLG)rearDynamic=VideoEncoder.DOLBY;
        dynamic=activeIndex()==1?VideoEncoder.SDR:rearDynamic;
        videoSize=new Size(preferences.getInt("width",4096),preferences.getInt("height",3072));
        manualExposure=preferences.getBoolean("manualExposure",false);
        iso=preferences.getInt("iso",100);
        shutter=preferences.getInt("shutter",50);shutterNs=preferences.getLong("shutterNs",1000000000L/shutter);manualWhiteBalance=preferences.getBoolean("manualWhiteBalance",false);kelvin=preferences.getInt("kelvin",5000);wbPreset=preferences.getInt("wbPreset",1);stabilization=preferences.getBoolean("stabilization",true);
        manualFocus=preferences.getBoolean("manualFocus",false);
        focusDiopters=preferences.getFloat("focus",0);
        awb=preferences.getInt("awb",CaptureRequest.CONTROL_AWB_MODE_AUTO);
        whiteBalanceLock=preferences.getBoolean("wbLock",false);
        softwareNoiseReduction=preferences.getBoolean("softwareNoiseReduction",false);softwareNoiseUltra=preferences.getBoolean("softwareNoiseUltra",false);softwareNoiseTele=preferences.getBoolean("softwareNoiseTele",false);grid=preferences.getBoolean("grid",true);
        rearRotationOverride=preferences.getInt("rearRotation",-1);
        physicalId=preferences.getString("physical","");
        rearLens=preferences.getString("rearLens",physicalId);
        wantRear=rearSessionWanted;exposureCompensation=preferences.getInt("exposureCompensation",0);rearZoom=preferences.getFloat("rearZoom",1f);zoom=zoomTarget=activeIndex()==1?1f:preferences.getFloat("zoom",1f);
        frontMirror=preferences.getBoolean("frontMirror",false);rearMirror=preferences.getBoolean("rearMirror",true);
        rearCaptureMirror = preferences.getBoolean("rearCaptureMirror", false);frontEisBlocked=preferences.getBoolean("frontEisBlocked",false);
        prompter = new PrompterSession(getSharedPreferences("prompter", MODE_PRIVATE));
        current=new java.lang.ref.WeakReference<>(this);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);uiMotion.snap(0,SystemClock.uptimeMillis());
        gripListener=new OrientationEventListener(this,android.hardware.SensorManager.SENSOR_DELAY_NORMAL){public void onOrientationChanged(int degrees){if(degrees<0)return;lastGripDegrees=degrees;if(diagnosticGrip>=0||!resumed)return;int rounded=((degrees+45)/90*90)%360;if(Math.abs(RotationMotion.shortest(degrees,rounded))<=30)setGripQuarter(((360-rounded)%360)/90);}};
        manager=(CameraManager)getSystemService(CAMERA_SERVICE);try{loficControl=new LoficControl(manager.getCameraCharacteristics("0"));}catch(Exception ignored){}LensSet.resolve(manager,"0");if(!physicalId.isEmpty()&&!LensSet.isRear(physicalId))physicalId="";if(!rearLens.isEmpty()&&!LensSet.isRear(rearLens))rearLens=physicalId;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        android.view.WindowManager.LayoutParams rotationWindow=getWindow().getAttributes();rotationWindow.rotationAnimation=android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_SEAMLESS;rotationWindow.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;getWindow().setAttributes(rotationWindow);
        getWindow().setColorMode(ActivityInfo.COLOR_MODE_HDR);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        root=new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        viewfinder=new SurfaceView(this);viewfinder.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);
        root.addView(viewfinder);
        hud=new CameraHud(this);
        root.addView(hud,new FrameLayout.LayoutParams(-1,-1));
        prompterPanel = new PrompterPanel(this, prompter, false, this::refreshPrompter,
                this::openPrompterSettings);
        root.addView(prompterPanel, new FrameLayout.LayoutParams(1, 1));
        blackCover=new View(this);blackCover.setBackgroundColor(Color.BLACK);blackCover.setVisibility(View.GONE);
        blackCover.setClickable(true);blackCover.setFocusable(false);blackCover.setContentDescription("主屏省电模式，双击恢复显示");
        GestureDetector wakeGesture=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent event){return true;}
            @Override public boolean onDoubleTap(MotionEvent event){wakeMainForTake();return true;}
        });
        blackCover.setOnTouchListener((v,event)->wakeGesture.onTouchEvent(event));
        root.addView(blackCover,new FrameLayout.LayoutParams(-1,-1));
        setContentView(root);
        viewfinder.getHolder().addCallback(new SurfaceHolder.Callback(){
            public void surfaceCreated(SurfaceHolder h){
                previewSurfaceVersion++;previewSurfaceChangedAt=SystemClock.uptimeMillis();
                if(resumed&&dual==null){
                    if(camera==null&&!busy)openCamera();else if(camera!=null&&pendingGeneration<0)refreshSession();else maybeBuildSession();
                }
            }
            public void surfaceChanged(SurfaceHolder h,int f,int w,int height){
                previewSurfaceVersion++;previewSurfaceChangedAt=SystemClock.uptimeMillis();maybeBuildSession();
            }
            public void surfaceDestroyed(SurfaceHolder h){
                previewSurfaceVersion++;previewSurfaceChangedAt=SystemClock.uptimeMillis();pendingGeneration=-1;
            }
        }
        );
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fitViewfinder());
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            root.post(this::fitViewfinder);
            return insets;
        });
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{
            Manifest.permission.CAMERA
        }
        ,10);
    }
    @Override public void onResume(){
        super.onResume();
        Diagnostics.event(this,"MAIN resume");
        frontResumed=true;
        resumed=true;if(gripListener!=null)gripListener.enable();
        if(cameraWorker.stopping()){refreshHud();return;}
        if(worker!=null){
            refreshHud();
            return;
        }
        startCameraWorker();
    }
    private void startCameraWorker(){
        if(!resumed||isFinishing()||isDestroyed()||cameraWorker.stopping()||worker!=null)return;
        worker=cameraWorker.start();
        worker.post(()->{String recovered=RecordingStorage.recoverOutstanding(this);if(!recovered.isEmpty())notifySave(recovered);});
        ((DisplayManager)getSystemService(DISPLAY_SERVICE)).registerDisplayListener(displayListener,main);
        if(viewfinder.getHolder().getSurface().isValid())openCamera();
        main.removeCallbacks(frameWatchdog);main.postDelayed(frameWatchdog,1000);
    }
    @Override public void onPause(){
        Diagnostics.event(this,"MAIN pause rear="+wantRear+" launching="+rearLaunching);
        frontResumed=false;
        if (prompterSettings != null && prompterSettings.isShowing()) prompterSettings.dismiss();
        if (!rearMonitorActive()) pausePrompter();
        main.removeCallbacks(persistControls);saveControls(true);
        super.onPause();
        if(!wantRear||(!rearLaunching&&rear==null))shutdown();
    }
    @Override public void onStop(){
        Diagnostics.event(this,"MAIN stop rear="+wantRear+" launching="+rearLaunching);
        super.onStop();
        if(!isChangingConfigurations())shutdown();
    }
    private void shutdown(){
        Diagnostics.event(this,"MAIN shutdown");stopVolumeZoom();cancelVolumeZoomAnimation();zoomTarget=zoom;
        if(cameraWorker.stopping()||(!resumed&&worker==null)){resumed=false;return;}
        resumed=false;cameraGeneration++;sessionGeneration++;pendingGeneration=-1;if(gripListener!=null)gripListener.disable();
        main.removeCallbacks(screenCheck);screenPolicy.userWake();setMainBlack(false);
        pausePrompter();
        main.removeCallbacks(ticker);main.removeCallbacks(previewBuildCheck);main.removeCallbacks(rearAttachCheck);main.removeCallbacks(openWatchdog);main.removeCallbacks(sessionWatchdog);main.removeCallbacks(frameWatchdog);
        try{
            ((DisplayManager)getSystemService(DISPLAY_SERVICE)).unregisterDisplayListener(displayListener);
        }
        catch(Exception ignored){
        }
        dismissRear();
        if(worker!=null){
            busy=true;
            cameraWorker.stop(()->{
                try{
                    if(recording)finishRecording(false);
                    else if(dual!=null||encoder!=null||pendingVideo!=null)abortRecording(new Exception("准备录制时已离开相机"));
                }finally{closeCamera();}
            },()->{
                worker=null;
                synchronized(controlLock){pendingControls=null;controlQueued=false;}
                busy=false;
                if(resumed&&!isFinishing()&&!isDestroyed())startCameraWorker();
            },e->Diagnostics.event(this,"SHUTDOWN "+e));
        }
    }

    @Override public void onDestroy(){if(analysisThread!=null){analysisThread.quitSafely();analysisWorker=null;}super.onDestroy();}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(request==10&&grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED&&resumed)openCamera();
        if(request==11){
            message("麦克风权限已处理，请再次按录像键。");
        }
    }
    private void returnToDesktop(){
        GlassDialog.dismissAll(this);
        main.removeCallbacks(persistControls);saveControls(true);
        // Leave the camera task intact; returning to it follows the normal resume path.
        Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(home);moveTaskToBack(true);
    }
    @Override public void onBackPressed(){returnToDesktop();}
    boolean isRecordingForRear(){return recording;}
    boolean isBusyForRear(){return busy;}
    long recordingElapsedMs(){return recording?Math.max(0,SystemClock.elapsedRealtime()-started):0;}
    // Zoom controls are only available on the logical rear camera.
    boolean fourCameraMode(){return activeIndex()==0 && physicalId.isEmpty();}
    private int volumeZoomKey=0;
    private long volumeZoomLast;
    private Runnable volumeZoomAnimation;private boolean wheelZoomRunning;
    private void cancelVolumeZoomAnimation(){if(volumeZoomAnimation!=null){main.removeCallbacks(volumeZoomAnimation);volumeZoomAnimation=null;}wheelZoomRunning=false;}
    private void smoothVolumeZoomStep(int direction){
        float base=(direction>0&&zoomTarget<zoom)||(direction<0&&zoomTarget>zoom)?zoom:zoomTarget;
        float target=zoomRange().clamp((Math.round(base*10f)+direction)/10f);
        smoothZoomTo(target,320,false);
    }
    private void smoothZoomTo(float target,long duration,boolean perceptual){
        target=zoomRange().clamp(target);
        cancelVolumeZoomAnimation();zoomTarget=target;
        final float from=zoom,to=target;final long start=SystemClock.uptimeMillis();
        volumeZoomAnimation=new Runnable(){public void run(){
            if(!resumed||!zoomAllowed()){volumeZoomAnimation=null;zoomTarget=zoom;return;}
            float t=Math.min(1f,(SystemClock.uptimeMillis()-start)/(float)duration);
            float eased=t*t*(3f-2f*t);
            zoom=perceptual?(float)(from*Math.pow(to/from,eased)):from+(to-from)*eased;zoomRequestedValue=zoom;zoomAppliedAfterMs=-1;zoomRequestedAt=SystemClock.uptimeMillis();updateControls();
            if(t<1f)main.postDelayed(this,16);else volumeZoomAnimation=null;
        }};
        main.post(volumeZoomAnimation);
    }
    private final Runnable volumeZoomStep=new Runnable(){public void run(){
        if(volumeZoomKey==0||!zoomAllowed()||busy||!resumed){stopVolumeZoom();return;}
        long now=SystemClock.uptimeMillis();float seconds=Math.min(.1f,(now-volumeZoomLast)/1000f);volumeZoomLast=now;
        float direction=volumeZoomKey==KeyEvent.KEYCODE_VOLUME_UP?1f:-1f;
        setZoomTarget(zoom*(float)Math.pow(1.60,direction*seconds));
        main.postDelayed(this,50);
    }};
    void stopVolumeZoom(){volumeZoomKey=0;main.removeCallbacks(volumeZoomStep);}
    boolean handleVolumeDown(int key,KeyEvent event){
        if(key!=KeyEvent.KEYCODE_VOLUME_UP&&key!=KeyEvent.KEYCODE_VOLUME_DOWN)return false;
        if(!zoomAllowed())return false;
        if(event.getRepeatCount()==0&&!busy&&resumed){
            stopVolumeZoom();volumeZoomKey=key;volumeZoomLast=SystemClock.uptimeMillis()+200;
            int direction=key==KeyEvent.KEYCODE_VOLUME_UP?1:-1;
            smoothVolumeZoomStep(direction);
            main.postDelayed(volumeZoomStep,200);
        }
        return true;
    }
    boolean handleVolumeUp(int key,KeyEvent event){
        if(key!=KeyEvent.KEYCODE_VOLUME_UP&&key!=KeyEvent.KEYCODE_VOLUME_DOWN)return false;
        boolean handled=zoomAllowed()||volumeZoomKey==key;
        if(volumeZoomKey==key)stopVolumeZoom();
        return handled;
    }
    @Override public boolean onKeyDown(int key,KeyEvent event){return handleVolumeDown(key,event)||super.onKeyDown(key,event);}
    @Override public boolean onKeyUp(int key,KeyEvent event){return handleVolumeUp(key,event)||super.onKeyUp(key,event);}
    void rearRecordPressed(RearPreviewActivity source){if(resumed&&rearRequested()&&rear==source&&source.ready(null)){wakeMainForTake();toggleRecord();}}
    String rearActiveLens(){String id=physicalId.isEmpty()?lastPhysical:physicalId;return LensSet.isRear(id)?id:"";}
    int rearControlBand(RearPreviewActivity source,int width,int height,int rightInset){if(videoSize==null||width<=0||height<=0)return 0;float[] coverage=RearGeometry.coverage((float)videoSize.getWidth()/videoSize.getHeight(),(float)width/height,rearPreviewRotation(source.getDisplay()),imageRotation(),rearMirror);return Math.max(0,(int)Math.floor(width*RearGeometry.rightMargin(coverage[0]))-rightInset);}
    boolean rearFocusTapped(RearPreviewActivity source,float x,float y,int width,int height){
        if(!resumed||!rearRequested()||rear!=source||width<=0||height<=0||videoSize==null)return false;
        int rotation=rearPreviewRotation(source.getDisplay()),viewingAngle=imageRotation();
        float[] point=RearGeometry.sensorPoint(x/width,y/height,(float)videoSize.getWidth()/videoSize.getHeight(),(float)width/height,rotation,viewingAngle,rearMirror);
        if(point==null)return false;boolean accepted=focusSensorPoint(point[0],point[1]);if(accepted){rearFocusX=point[0];rearFocusY=point[1];monitorSnapshot();}return accepted;
    }

    private volatile String lastSaveStatus="";
    private void notifySave(String text){lastSaveStatus=text;main.post(()->{message(text);Toast.makeText(this,text,Toast.LENGTH_LONG).show();});}
    private void message(String text){
        main.post(()->{
            message=text;refreshHud();
        }
        );
    }
    private void refreshHud(){
        if(hud!=null&&!mainBlack)hud.invalidate();
    }
    private void busy(boolean value){
        busy=value||cameraWorker.stopping();
        Diagnostics.state(this,busy,recording,previewReady(),cameraId,fps);
        main.post(()->refreshHud());
    }
    private void checkFrames(){
        if(resumed&&!cameraWorker.stopping()&&camera!=null&&session!=null&&!recording&&!busy
                &&SystemClock.uptimeMillis()-lastFrameAt>2500){
            frameStalls++;
            Diagnostics.event(this,"FRAME stall "+frameStalls+" lens="+physicalId+" fps="+fps+" safe="+safeRebuild);
            if(activeIndex()==1&&stabilization&&!frontEisBlocked){frontEisBlocked=true;saveControls();Diagnostics.event(this,"FRONT eis fallback");message("前置不支持防抖，已自动关闭");refreshSession(true);}
            else if(!safeRebuild){
                // 120 帧路径一直强制关闭手动曝光/对焦/白平衡，且工作正常；这里用同一组合做一次自愈，
                // 避免物理流会话建立成功却因手动控制键停帧而永久冻结。只在卡住后临时生效，不写入偏好。
                safeRebuild=true;manualExposure=false;manualFocus=false;manualWhiteBalance=false;whiteBalanceLock=false;focusRegion=null;singleAf=false;
                message("预览已停止，正在关闭手动参数重试");
                refreshSession(true);
            }else error("预览画面已停止",new IllegalStateException("持续没有新帧"));
        }
        main.removeCallbacks(frameWatchdog);
        if(resumed)main.postDelayed(frameWatchdog,1000);
    }
    private void openWatch(){
        if(!resumed||camera!=null||cameraWorker.stopping())return;
        if(openRetries<1){openRetries++;Diagnostics.event(this,"OPEN timeout retry lens="+physicalId);openCamera();return;}
        error("打开镜头超时",new IllegalStateException("相机服务未响应"));
    }
    private void error(String label,Exception e){
        main.removeCallbacks(openWatchdog);failure=label+"："+e.getMessage();
        Diagnostics.event(this,"ERROR "+failure);
        android.util.Log.e("OpenGateLab",failure,e);
        message(failure);
        busy(false);
    }
    private int dp(float n){
        return (int)(getResources().getDisplayMetrics().density*n);
    }
    private long requestedProfile(){
        return dynamic==VideoEncoder.SDR?DynamicRangeProfiles.STANDARD:DynamicRangeProfiles.HLG10;
    }
    private String dynamicName(){
        return dynamic==VideoEncoder.DOLBY?"杜比视界":dynamic==VideoEncoder.HLG?"HLG10 HDR":"SDR";
    }
    private int[] bitrateTiers(){String key=videoSize+":"+fps+":"+dynamic;if(bitrateChoices==null||!key.equals(bitrateChoiceKey)){bitrateChoices=BitrateOptions.tiers(videoSize.getWidth(),videoSize.getHeight(),fps,dynamic);bitrateChoiceKey=key;}return bitrateChoices;}
    private int bitrate(){int[] tiers=bitrateTiers();return tiers[Math.max(0,Math.min(tiers.length-1,bitrateTier))];}
    private int bitrateFor(int colour){int[] tiers=BitrateOptions.tiers(videoSize.getWidth(),videoSize.getHeight(),fps,colour);return tiers[Math.max(0,Math.min(tiers.length-1,bitrateTier))];}
    private void saveControls(){saveControls(false);}
    private void saveControls(boolean flush){
        if(preferences==null)return;
        android.content.SharedPreferences.Editor saved=preferences.edit().putBoolean("histogramEnabled",histogramEnabled).putInt("zebraPercent",zebraPercent).putBoolean("softwareNoiseReduction",softwareNoiseReduction).putBoolean("softwareNoiseUltra",softwareNoiseUltra).putBoolean("softwareNoiseTele",softwareNoiseTele).putInt("rearDynamic",rearDynamic).putInt("bitrateTier",bitrateTier).putInt("meteringMode",meteringMode).putFloat("meterX",meterX).putFloat("meterY",meterY).putString("camera",cameraId).putString("physical",physicalId).putString("rearLens",rearLens).putBoolean("frontMirror",frontMirror).putBoolean("rearCaptureMirror",rearCaptureMirror).putBoolean("rearMirror",rearMirror).putBoolean("autoMainBlack",screenPolicy.enabled()).putInt("fps",fps).putInt("dynamic",dynamic).putInt("width",videoSize.getWidth()).putInt("height",videoSize.getHeight()).putBoolean("manualExposure",manualExposure).putInt("iso",iso).putInt("shutter",shutter).putLong("shutterNs",shutterNs).putBoolean("manualWhiteBalance",manualWhiteBalance).putInt("kelvin",kelvin).putInt("wbPreset",wbPreset).putBoolean("stabilization",stabilization).putBoolean("manualFocus",manualFocus).putFloat("focus",focusDiopters).putInt("awb",awb).putBoolean("wbLock",whiteBalanceLock).putBoolean("grid",grid).putInt("loficMode",loficMode).putInt("rearRotation",rearRotationOverride).putInt("exposureCompensation",exposureCompensation).putFloat("zoom",zoom).putFloat("rearZoom",activeIndex()==0?zoom:rearZoom).putBoolean("frontEisBlocked",frontEisBlocked);if(flush)saved.commit();else saved.apply();
    }
    private CameraControls controls(){
        CameraControls c=new CameraControls();
        c.exposure=manualExposure;
        c.focus=manualFocus;
        c.iso=iso;
        c.shutter=shutter;c.exposureNs=shutterNs;c.manualWb=manualWhiteBalance;c.kelvin=kelvin;c.wbPreset=wbPreset;
        c.awb=awb;
        c.wbLock=whiteBalanceLock;
        c.diopters=focusDiopters;
        c.region=focusRegion;
        c.singleAf=singleAf;
        c.ev=exposureCompensation;c.metering=meteringMode;c.meterX=meterX;c.meterY=meterY;c.stabilize=stabilization;
        return c;
    }
    private void openCamera(){
        String requested=cameraId+"|"+physicalId;
        if(SystemClock.uptimeMillis()-lastOpenAt<400&&camera!=null&&requested.equals(openKey))return;
        lastOpenAt=SystemClock.uptimeMillis();openKey=requested;
        main.removeCallbacks(openWatchdog);main.postDelayed(openWatchdog,3000);
        Diagnostics.event(this,"OPEN start "+requested+" fps="+fps);
        if(!resumed||worker==null||cameraWorker.stopping()||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;if(fps>=120&&!probingHighSpeed&&!lensSupports120(activeLensId())){fps=60;Size fallback=sixtySize();if(fallback!=null)videoSize=fallback;dynamic=activeIndex()==1?VideoEncoder.SDR:rearDynamic;saveControls();}
        if(fps>=120&&!probingHighSpeed){if(activeIndex()==0&&physicalId.isEmpty()){String mainSpeed=LensSet.id(LensSet.MAIN);physicalId=rearLens=mainSpeed==null?"2":mainSpeed;zoom=zoomTarget=rearZoom=1;}String fastId=activeIndex()==1?"1":physicalId;if(!highSpeedOk(fastId,videoSize)){if("1".equals(fastId)&&highSpeedOk(fastId,new Size(1920,1080)))videoSize=new Size(1920,1080);else{fps=30;message("此镜头／清晰度不支持已验证的120帧，已切回30帧");}}if(fps>=120){dynamic=VideoEncoder.SDR;loficMode=0;}}
        exposureHistogram=null;histogramSource=-1;busy(true);openKey=cameraId+"|"+physicalId;
        int generation=++cameraGeneration;
        String id=cameraId;
        worker.post(()->{
            closeCamera();try{Thread.sleep(60);}catch(Exception ignored){} // 等 HAL 真正释放上一个设备后再开
            try{
                logicalChars=manager.getCameraCharacteristics(id);chars=physicalId.isEmpty()?logicalChars:manager.getCameraCharacteristics(physicalId);controlChars=null;facts=new CameraFacts(physicalId.isEmpty()?id:physicalId,chars,logicalChars);lensFacts.put(facts.id,facts);for(String physical:logicalChars.getPhysicalCameraIds())if(!lensFacts.containsKey(physical))lensFacts.put(physical,new CameraFacts(physical,manager.getCameraCharacteristics(physical)));sizes.clear();
                StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);Rect active=chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                for(Size s:map.getOutputSizes(MediaRecorder.class)){
                    double ratio=(double)s.getWidth()/s.getHeight();if(s.getWidth()>=1280&&s.getWidth()<=4096&&Math.abs(ratio-(double)active.width()/active.height())<0.015&&!sizes.contains(s))sizes.add(s);
                }
                sizes.sort((a,b)->{
                    boolean af=isFull(a),bf=isFull(b);return af!=bf?(af?-1:1):Long.compare((long)b.getWidth()*b.getHeight(),(long)a.getWidth()*a.getHeight());
                }
                );
                if(fps<120&&!sizes.contains(videoSize)&&!sizes.isEmpty()){Size selected=null;final int targetWidth=videoSize.getWidth(),targetHeight=videoSize.getHeight();for(Size option:sizes){if(!isFull(option))continue;if(selected==null||Math.abs(option.getWidth()-targetWidth)<Math.abs(selected.getWidth()-targetWidth)||(Math.abs(option.getWidth()-targetWidth)==Math.abs(selected.getWidth()-targetWidth)&&Math.abs(option.getHeight()-targetHeight)<Math.abs(selected.getHeight()-targetHeight)))selected=option;}if(selected==null)for(Size option:sizes)if(selected==null||Math.abs(option.getWidth()-targetWidth)<Math.abs(selected.getWidth()-targetWidth))selected=option;if(selected!=null)videoSize=selected;}if(!supports(videoSize,fps)){if(fps==60){Size sixtys=sixtySize();if(sixtys!=null)videoSize=sixtys;}if(!supports(videoSize,fps))fps=30;dynamic=activeIndex()==1?VideoEncoder.SDR:rearDynamic;if(!supports(videoSize,fps)){dynamic=VideoEncoder.SDR;if(!supports(videoSize,30))for(Size option:sizes)if(isFull(option)&&supports(option,30)){videoSize=option;break;}}}
                manager.openCamera(id,new CameraDevice.StateCallback(){
                    public void onOpened(CameraDevice d){
                        if(!resumed||cameraWorker.stopping()||generation!=cameraGeneration){
                            d.close();return;
                        }
                        main.removeCallbacks(openWatchdog);openRetries=0;camera=d;failure="";main.post(()->refreshSession(false));
                    }
                    public void onDisconnected(CameraDevice d){
                        if(dual instanceof DualRecorder&&((DualRecorder)dual).owns(d)){((DualRecorder)dual).deviceFailed(d,new Exception("相机已断开"));return;}d.close();if(camera==d){camera=null;error("相机已断开",new Exception("请退出后重新打开"));}
                    }
                    public void onError(CameraDevice d,int code){
                        if(dual instanceof DualRecorder&&((DualRecorder)dual).owns(d)){((DualRecorder)dual).deviceFailed(d,new Exception("相机错误 "+code));return;}d.close();if(camera==d){camera=null;error("相机错误",new Exception("代码 "+code));}
                    }
                }
                ,worker);
            }
            catch(Exception e){
                error("打开镜头失败",e);
            }
        }
        );
    }
    private boolean isFull(Size s){
        if(chars==null)return false;
        Rect a=chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        return a!=null&&Math.abs((double)s.getWidth()/s.getHeight()-(double)a.width()/a.height())<0.015;
    }
    private Size choosePreview(){
        StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] available=map.getOutputSizes(SurfaceHolder.class);
        Size best=null;
        double score=Double.MAX_VALUE;
        for(Size s:available){
            double x=Math.abs((double)s.getWidth()/s.getHeight()-(double)videoSize.getWidth()/videoSize.getHeight())*10000+Math.abs(s.getWidth()-1280)/100.0;
            if(x<score){
                score=x;
                best=s;
            }
        }
        return best;
    }
    int imageRotation(){return orientationLocked?orientationAtStart:OrientationMath.imageRotation(gripQuarter);}
    int uiQuarter(){return gripQuarter;}
    float uiAngle(){return uiMotion.value(SystemClock.uptimeMillis());}


    private Insets safeInsets(){WindowInsets inset=root.getRootWindowInsets();return inset==null?Insets.NONE:inset.getInsets(WindowInsets.Type.displayCutout());}
    private CameraLayout cameraLayout() {
        return cameraLayout(prompterProgress);
    }

    private CameraLayout cameraLayout(float progress) {
        Insets insets = safeInsets();
        return new CameraLayout(root.getWidth(), root.getHeight(),
                getResources().getDisplayMetrics().density, insets.left, insets.top,
                insets.right, insets.bottom, progress);
    }
    private float menuAnchorX=Float.NaN,menuAnchorY=Float.NaN;
    PointF menuAnchor(){return Float.isNaN(menuAnchorX)?new PointF(root.getWidth()/2f,root.getHeight()/2f):new PointF(menuAnchorX,menuAnchorY);}
    Point rootScreenOrigin(){int[] p=new int[2];root.getLocationOnScreen(p);return new Point(p[0],p[1]);}
    RectF menuArea(){return menuArea(menuAnchor(),false);}
    RectF menuArea(PointF a,boolean compact){return menuArea(a,compact,false);}
 RectF menuArea(PointF a,boolean compact,boolean tall){
        Insets in=safeInsets();float margin=dp(12),left=in.left+margin,right=root.getWidth()-in.right-margin,top=in.top+margin,bottom=root.getHeight()-in.bottom-margin;
        float width=compact?right-left:Math.min(dp(260),right-left),height=Math.min(dp(compact?76:tall?620:240),bottom-top);float x=Math.max(left,Math.min(right-width,a.x-width/2));
        float gap=dp(compact?24:18);float y=a.y<(top+bottom)/2?a.y+gap:a.y-gap-height;y=Math.max(top,Math.min(bottom-height,y));return new RectF(x,y,x+width,y+height);
    }
    private Size displayBufferSize(){return new Size(previewSize.getHeight(),previewSize.getWidth());}
    private void updateDisplayBuffer(){Size size=displayBufferSize();viewfinder.getHolder().setFixedSize(size.getWidth(),size.getHeight());}


    private void fitViewfinder() {
        if (root.getWidth() == 0 || root.getHeight() == 0) return;
        RectF base = cameraLayout(0).preview;
        int width = Math.round(base.width()), height = Math.round(base.height());
        int left = Math.round(base.left), top = Math.round(base.top);
        FrameLayout.LayoutParams old = (FrameLayout.LayoutParams) viewfinder.getLayoutParams();
        if (old.width != width || old.height != height
                || old.leftMargin != left || old.topMargin != top) {
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
            params.leftMargin = left;
            params.topMargin = top;
            viewfinder.setLayoutParams(params);
        }
        placePrompter();
        applyPrompterProgress(prompterProgress);
    }

    private void applyPrompterProgress(float progress) {
        prompterProgress = progress;
        // Translate the existing preview layer. Its buffer and camera session stay attached.
        float travel = cameraLayout(0).preview.top;
        viewfinder.setTranslationY(-Math.round(travel) * progress);
        float alpha = Math.min(1f, progress / .42f);
        prompterPanel.followPreview(travel * (1 - progress), alpha,
                prompterLayoutAnimator != null);
        refreshHud();
    }

    private void updatePrompterMode() {
        boolean enabled = prompter.enabled();
        if (enabled == prompterMode) return;
        prompterMode = enabled;
        if (prompterLayoutAnimator != null) {
            prompterLayoutAnimator.removeAllListeners();
            prompterLayoutAnimator.cancel();
            prompterLayoutAnimator = null;
        }
        float target = enabled ? 1f : 0f;
        if (root.getWidth() == 0 || !android.animation.ValueAnimator.areAnimatorsEnabled()
                || target == prompterProgress) {
            placePrompter();
            applyPrompterProgress(target);
            return;
        }
        placePrompter();
        hud.resetPressForLayout();
        android.animation.ValueAnimator animator =
                android.animation.ValueAnimator.ofFloat(prompterProgress, target);
        prompterLayoutAnimator = animator;
        animator.setDuration(Math.max(120, Math.round(520 * Math.abs(target - prompterProgress))));
        animator.setInterpolator(MenuMotion.EXIT);
        animator.addUpdateListener(value -> applyPrompterProgress((float) value.getAnimatedValue()));
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                prompterLayoutAnimator = null;
                applyPrompterProgress(target);
                refreshPrompter();
                hud.sendAccessibilityEvent(
                        android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
                monitorSnapshot();
            }
        });
        animator.start();
    }

    private void setGripQuarter(int q){q&=3;if(q==gripQuarter)return;gripQuarter=q;uiMotion.target(q*90,SystemClock.uptimeMillis());if(rear!=null)rear.recordingOrientation(q);placePrompter();if(!orientationLocked)syncPresentation();GlassDialog.reflow(this);refreshHud();monitorSnapshot();}
    private void syncPresentation(){if(root==null)return;if(previewRouter!=null)previewRouter.orientation(imageRotation(),rear==null?0:rearPreviewRotation(rear.getDisplay()));if(dual!=null&&rear!=null)dual.rearRotation(rearPreviewRotation(rear.getDisplay()));refreshHud();}
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);fitViewfinder();updateDisplayBuffer();GlassDialog.reflow(this);}
    private boolean softwareNoiseSupported(){return false;}
    private boolean noisePreference(){return NoisePolicy.selected(activeIndex()==0,physicalId,softwareNoiseReduction,softwareNoiseUltra,softwareNoiseTele);}
    private void applySoftwareNoise(){boolean enabled=noisePreference()&&softwareNoiseSupported();if(previewRouter!=null)previewRouter.noiseReduction(enabled);if(dual instanceof DualRecorder)((DualRecorder)dual).noiseReduction(enabled);}
    private void selectSoftwareNoise(boolean value,boolean persist){
        if(!softwareNoiseSupported())return;
        int lensRole=LensSet.role(physicalId);if(lensRole==LensSet.ULTRA)softwareNoiseUltra=value;else if(lensRole==LensSet.TELE||lensRole==LensSet.PERI)softwareNoiseTele=value;else softwareNoiseReduction=value;
        if(persist)saveControls();applySoftwareNoise();monitorSnapshot();refreshHud();
    }
    void diagnosticSoftwareNoise(boolean value){selectSoftwareNoise(value,false);}


    void diagnosticColor(String label){if(label==null||!label.matches("[a-zA-Z0-9_-]{1,40}"))return;java.util.function.Consumer<HdrRouter.ColorFrame> callback=frame->{Handler handler=worker;if(handler!=null)handler.post(()->{try{int[] pixels=new int[frame.width*frame.height];for(int y=0;y<frame.height;y++)for(int x=0;x<frame.width;x++){int p=((frame.height-1-y)*frame.width+x)*4;pixels[y*frame.width+x]=0xff000000|((frame.rgba[p]&255)<<16)|((frame.rgba[p+1]&255)<<8)|(frame.rgba[p+2]&255);}Bitmap bitmap=Bitmap.createBitmap(pixels,frame.width,frame.height,Bitmap.Config.ARGB_8888);File folder=getExternalFilesDir(null);try(FileOutputStream output=new FileOutputStream(new File(folder,"color-"+label+".png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,output);}bitmap.recycle();JSONObject metadata=new JSONObject().put("capture",lastResult).put("settings",settingsSnapshot()).put("router",dual!=null?dual.report():previewRouter!=null?previewRouter.report():JSONObject.NULL).put("timestamp",frame.timestamp);try(FileOutputStream output=new FileOutputStream(new File(folder,"color-"+label+".json"))){output.write(metadata.toString(2).getBytes("UTF-8"));}}catch(Exception ignored){}});};if(dual!=null)dual.colorSnapshot(callback);else if(previewRouter!=null)previewRouter.colorSnapshot(callback);}
    void diagnosticAudit(String label){if(worker==null||label==null||!label.matches("[a-zA-Z0-9_-]{1,40}"))return;worker.post(()->{try{TotalCaptureResult result=latestNative;if(result==null)return;JSONObject audit=new JSONObject();audit.put("request",Diagnostics.metadata(result.getRequest()));audit.put("result",Diagnostics.metadata(result));audit.put("router",dual!=null?dual.report():previewRouter!=null?previewRouter.report():JSONObject.NULL);try(java.io.FileOutputStream output=new java.io.FileOutputStream(new java.io.File(getExternalFilesDir(null),"audit-"+label+".json"))){output.write(audit.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));}}catch(Exception ignored){}});}
    void diagnosticFocus(float x,float y){tapFocus(viewfinder.getX()+viewfinder.getWidth()*x,viewfinder.getY()+viewfinder.getHeight()*y);}
    void diagnosticFront(boolean solo,boolean full){if(recording||busy)return;diagnosticSolo=solo;diagnosticFullPreview=full;frontMirror=true;saveControls();refreshSession();}
    void diagnosticStandby(boolean standby){if(recording||busy||worker==null)return;if(standby){worker.post(()->{closeCamera();lastResult=new JSONObject();busy(false);message("相机待机");});}else openCamera();}
    void diagnosticOrientation(int requested){if(requested==10){diagnosticGrip=-1;if(lastGripDegrees>=0)setGripQuarter(((360-((lastGripDegrees+45)/90*90)%360)%360)/90);return;}int q=requested==1?0:requested==0?1:requested==9?2:requested==8?3:-1;if(q>=0){diagnosticGrip=q;setGripQuarter(q);}}
    private void lockOrientation(){orientationAtStart=OrientationMath.imageRotation(gripQuarter);orientationLocked=true;Diagnostics.event(this,"ORIENTATION file="+orientationAtStart);}
    private void unlockOrientation(){main.post(()->{orientationLocked=false;syncPresentation();refreshHud();});}
    private void refreshSession(){refreshSession(false);}
    private void refreshSession(boolean retry){
        if(!retry)previewSurfaceRetries=0;
        if(!resumed||worker==null||cameraWorker.stopping())return;
        if(camera==null){openCamera();return;}
        busy(true);main.removeCallbacks(sessionWatchdog);main.postDelayed(sessionWatchdog,5000);
        pendingGeneration=++sessionGeneration;
        previewSize=choosePreview();
        rearPreviewSize=new Size(640,Math.abs((double)videoSize.getWidth()/videoSize.getHeight()-16.0/9)<0.015?360:480);
        dynamicProfile=requestedProfile();
        int generation=pendingGeneration;
        worker.post(()->{
            closeSession();main.post(()->{
                if(!resumed||generation!=pendingGeneration)return;
                fitViewfinder();updateDisplayBuffer();
                if(rearRequested()&&rear==null&&!rearLaunching)showRear();if(!rearRequested()&&rear!=null)dismissRear();
                if(rear!=null)rear.setSize(rearPreviewSize);
                main.removeCallbacks(previewBuildCheck);main.postDelayed(previewBuildCheck,80);
            }
            );
        }
        );
    }
    private void maybeBuildSession(){
        if(!resumed||cameraWorker.stopping()||pendingGeneration<0||camera==null||!viewfinder.getHolder().getSurface().isValid())return;
        Rect frame=viewfinder.getHolder().getSurfaceFrame();
        Size expected=displayBufferSize();if(frame.width()!=expected.getWidth()||frame.height()!=expected.getHeight()){main.removeCallbacks(previewBuildCheck);main.postDelayed(previewBuildCheck,80);return;}
        if(rearRequested()&&(rear==null||!rear.ready(rearPreviewSize))){main.removeCallbacks(previewBuildCheck);main.postDelayed(previewBuildCheck,80);return;}
        if(SystemClock.uptimeMillis()-previewSurfaceChangedAt<60||(rearRequested()&&rear!=null&&!rear.bindingReady())){main.removeCallbacks(previewBuildCheck);main.postDelayed(previewBuildCheck,60);return;}
        final int surfaceVersion=previewSurfaceVersion;
        final int generation=pendingGeneration;
        pendingGeneration=-1;
                final CameraControls values=controls();
        final Surface front=viewfinder.getHolder().getSurface();
        final Surface back=rear==null?null:rear.recordingSurface();
        final Handler callbackWorker=worker;
        worker.post(()->{try{if(camera==null||!resumed||generation!=sessionGeneration)return;if(surfaceVersion!=previewSurfaceVersion||!front.isValid()||(back!=null&&!back.isValid())){retryPreviewSurface(generation,new IllegalStateException("预览显示区域正在改变"));return;}DynamicRangeProfiles profiles=chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);if(dynamicProfile!=DynamicRangeProfiles.STANDARD&&(profiles==null||!profiles.getSupportedProfiles().contains(dynamicProfile)))throw new IllegalArgumentException("此镜头未开放所选HDR采集能力");
            Size sourceSize=diagnosticFullPreview?videoSize:previewSize;previewRouter=new HdrRouter(null,sourceSize.getWidth(),sourceSize.getHeight(),dynamic!=VideoEncoder.SDR);previewRouter.fixedPrimary(90);previewRouter.noiseReduction(noisePreference()&&softwareNoiseSupported());previewRouter.analysis(monitorAnalysis);previewRouter.monitorErrors(error->main.post(()->rearMonitorFailed(error)));previewRouter.select(activeIndex());previewRouter.mirrorFront(frontMirror&&fps<120);previewRouter.mirrorRearCapture(rearCaptureMirror&&fps<120&&loficMode!=1);previewRouter.mirrorRear(rearMirror);previewRouter.displays(front,back,rear==null?0:rearPreviewRotation(rear.getDisplay()));previewRouter.orientation(imageRotation(),rear==null?0:rearPreviewRotation(rear.getDisplay()));
            Surface input=previewRouter.input(activeIndex());OutputConfiguration output=new OutputConfiguration(input);output.setDynamicRangeProfile(dynamicProfile);output.setMirrorMode(OutputConfiguration.MIRROR_MODE_NONE);output.setTimestampBase(OutputConfiguration.TIMESTAMP_BASE_SENSOR);if(!physicalId.isEmpty())output.setPhysicalCameraId(physicalId);if(fps>30){long[] uses=chars.get(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES);if(uses!=null)for(long use:uses)if(use==CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD)output.setStreamUseCase(use);}
            CaptureRequest.Builder request=camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);request.addTarget(input);applyControls(request,values);request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<>(fps,fps));request.setTag(Boolean.FALSE);repeating=request;
            SessionConfiguration config=new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,Collections.singletonList(output),r->callbackWorker.post(r),new CameraCaptureSession.StateCallback(){public void onConfigured(CameraCaptureSession configured){if(!resumed||cameraWorker.stopping()||generation!=sessionGeneration){configured.close();return;}if(surfaceVersion!=previewSurfaceVersion){configured.close();retryPreviewSurface(generation,new IllegalStateException("预览显示区域已更新"));return;}session=configured;failure="";sessionTimeouts=0;lastFrameAt=SystemClock.uptimeMillis();frameStalls=0;main.removeCallbacks(openWatchdog);main.removeCallbacks(sessionWatchdog);Diagnostics.event(MainActivity.this,"SESSION ready fps="+fps+" "+videoSize.getWidth()+"x"+videoSize.getHeight()+" dyn="+dynamic+" physical="+physicalId+" zoom="+zoom+" exposure="+values.exposure+" focus="+values.focus+" wb="+values.manualWb+" lock="+values.wbLock);try{configured.setRepeatingRequest(request.build(),capture,worker);busy(false);message(dynamicName()+" · "+videoSize+" · "+fps+"帧/秒");}catch(Exception e){error("启动预览失败",e);}}public void onConfigureFailed(CameraCaptureSession failed){failed.close();if(!resumed||cameraWorker.stopping()||generation!=sessionGeneration)return;error("预览组合不支持",new Exception("系统未建立当前预览组合"));}});config.setSessionParameters(request.build());config.setColorSpace(dynamic==VideoEncoder.SDR?ColorSpace.Named.SRGB:ColorSpace.Named.BT2020_HLG);camera.createCaptureSession(config);
        }catch(Exception e){if(surfaceVersion!=previewSurfaceVersion||!front.isValid()||(back!=null&&!back.isValid())||String.valueOf(e.getMessage()).contains("valid Surface"))retryPreviewSurface(generation,e);else error("配置预览失败",e);}});
    }
    private void watchSession(){
        if(!resumed||recording||previewReady())return;
        if(sessionTimeouts>=2){error("预览未恢复",new IllegalStateException("会话超时"));return;}
        sessionTimeouts++;Diagnostics.event(this,"SESSION timeout "+sessionTimeouts+" fps="+fps+" lens="+physicalId);
        fps=Math.min(fps,60);dynamic=VideoEncoder.SDR;loficMode=0;
        message("预览超时，已切到 60 fps 重试");saveControls();refreshSession(true);
    }
    private void retryPreviewSurface(int generation,Exception cause){
        if(!resumed||generation!=sessionGeneration)return;
        closeSession();
        main.post(()->{if(!resumed||worker==null||generation!=sessionGeneration)return;
            if(previewSurfaceRetries>=3){error("预览显示区域未就绪",cause);return;}
            previewSurfaceRetries++;Diagnostics.event(this,"PREVIEW surface retry "+previewSurfaceRetries+" "+cause);
            main.postDelayed(()->{if(resumed&&worker!=null&&generation==sessionGeneration)refreshSession(true);},100);
        });
    }
    private CameraCharacteristics pickControls(CameraCharacteristics base){
 if(base==null)return null;int best=controlScore(base);CameraCharacteristics chosen=base;
 if(logicalChars!=null)for(String pid:logicalChars.getPhysicalCameraIds())try{CameraCharacteristics candidate=manager.getCameraCharacteristics(pid);int score=controlScore(candidate);if(score>best){best=score;chosen=candidate;}}catch(Exception ignored){}
 return chosen;
 }
 private int controlScore(CameraCharacteristics c){
 if(c==null)return -1;int score=0;Integer ae=c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);if(ae!=null&&ae>0)score+=8;Integer af=c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);if(af!=null&&af>0)score+=4;
 if(CameraFacts.byName(c,"android.colorCorrection.colorTemperatureRange")!=null)score+=2;
 for(CaptureRequest.Key<?> key:c.getAvailableCaptureRequestKeys())if("android.colorCorrection.colorTemperature".equals(key.getName())){score+=2;break;}
 return score;
 }
 private static int afModeFor(CameraCharacteristics caps,boolean single){
        int[] modes=caps.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if(modes==null)return single?CaptureRequest.CONTROL_AF_MODE_AUTO:CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO;
        boolean caf=false,auto=false,off=false;
        for(int m:modes){if(m==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)caf=true;else if(m==CaptureRequest.CONTROL_AF_MODE_AUTO)auto=true;else if(m==CaptureRequest.CONTROL_AF_MODE_OFF)off=true;}
        if(single&&auto)return CaptureRequest.CONTROL_AF_MODE_AUTO;
        if(caf)return CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO;
        if(auto)return CaptureRequest.CONTROL_AF_MODE_AUTO;
        return off?CaptureRequest.CONTROL_AF_MODE_OFF:CaptureRequest.CONTROL_AF_MODE_AUTO;
    }
 private void applyControls(CaptureRequest.Builder r,CameraControls c){
  
  
        applyControls(r,c,chars,physicalId,zoom);
    }
    private void applyControls(CaptureRequest.Builder r,CameraControls c,CameraCharacteristics caps,String forced,float ratio){
        if(controlChars==null)controlChars=pickControls(caps);CameraCharacteristics control=controlChars==null?caps:controlChars;
 if(fps>=120){c.exposure=false;c.focus=false;c.manualWb=false;c.singleAf=false;c.region=null;}r.set(CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_AUTO);r.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE,CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF);if(loficControl!=null)loficControl.apply(r,loficMode,LensSet.isMain(forced),forced.isEmpty()&&Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(caps.get(CameraCharacteristics.LENS_FACING)));
        boolean front=Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT).equals(caps.get(CameraCharacteristics.LENS_FACING));boolean stable=c.stabilize&&fps<120&&forced.isEmpty()&&!(front&&frontEisBlocked);int[] eisModes=control.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);int[] oisModes=control.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);int eisMode=CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,oisMode=CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF;if(stable&&eisModes!=null){boolean full=false,preview=false;for(int m:eisModes){if(m==CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)full=true;else if(m==2 /* CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW */)preview=true;}eisMode=full?CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON:preview?2 /* CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW */:CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF;}if(stable&&oisModes!=null)for(int m:oisModes)if(m==CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)oisMode=CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON;r.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,eisMode);r.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,oisMode);
         
        boolean ratioZoom=!front&&forced.isEmpty();boolean cropZoom=!ratioZoom;Range<Float> ratioRange=control.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);float wanted=ratio;r.set(CaptureRequest.CONTROL_ZOOM_RATIO,ratioZoom?wanted:1.0f);
        String zoomKey=fps+"|"+physicalId+"|"+zoom+"|"+wanted+"|"+ratioRange;if(!zoomKey.equals(lastZoomLog)){lastZoomLog=zoomKey;Diagnostics.event(this,"ZOOM zoom="+zoom+" sent="+wanted+" ratioZoom="+ratioZoom+" cropMove="+cropZoom+" range="+ratioRange);}
        Rect active=caps.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);Rect cropRect=active==null?null:new Rect(active);if(cropZoom&&active!=null&&wanted>1.0001f){float z=Math.max(1f,Math.min(wanted,zoomMax()));int cw=Math.max(2,Math.round(active.width()/z)),ch=Math.max(2,Math.round(active.height()/z));int left=Math.max(active.left,Math.min(active.right-cw,active.centerX()-cw/2));int top=Math.max(active.top,Math.min(active.bottom-ch,active.centerY()-ch/2));cropRect=new Rect(left,top,left+cw,top+ch);}if(cropRect!=null)r.set(CaptureRequest.SCALER_CROP_REGION,cropRect);
        r.set(CaptureRequest.SCALER_ROTATE_AND_CROP,CaptureRequest.SCALER_ROTATE_AND_CROP_NONE);
        r.set(CaptureRequest.CONTROL_AUTOFRAMING,CaptureRequest.CONTROL_AUTOFRAMING_OFF);
        Range<Integer> range=null;
        Range<Integer>[] ranges=caps.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if(ranges!=null)for(Range<Integer> f:ranges)if(f.contains(fps)&&(range==null||f.getUpper()-f.getLower()<range.getUpper()-range.getLower()))range=f;
        if(range!=null)r.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,range);
        if(c.exposure){
            Range<Long> times=caps.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            Range<Integer> isoRange=caps.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if(times==null||isoRange==null)throw new IllegalArgumentException("镜头未公开手动曝光");
            r.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
            r.set(CaptureRequest.SENSOR_EXPOSURE_TIME,times.clamp(Math.min(c.exposureNs,1000000000L/fps)));
            r.set(CaptureRequest.SENSOR_SENSITIVITY,isoRange.clamp(c.iso));
            r.set(CaptureRequest.SENSOR_FRAME_DURATION,1000000000L/fps);
        }
        else{
            r.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
            Range<Integer> ev=caps.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            if(ev!=null)r.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,ev.clamp(c.ev));
        }
        MeteringControl.apply(r,control,fps>=120?0:c.metering,c.meterX,c.meterY,(double)videoSize.getWidth()/videoSize.getHeight());
CameraFacts colourFacts=capabilityFacts.get(control);if(colourFacts==null){colourFacts=new CameraFacts("",control);capabilityFacts.put(control,colourFacts);}colourFacts.whiteBalance(r,c.manualWb,c.kelvin,c.wbLock);if(!c.manualWb&&c.wbPreset>0)r.set(CaptureRequest.CONTROL_AWB_MODE,c.wbPreset);WhiteBalanceSmoother.apply(r,c.manualWb,c.kelvin,forced.isEmpty()?lastPhysical:forced,caps,dynamic!=VideoEncoder.SDR);
        if(c.focus){
            Float max=caps.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            if(max==null||max<=0)throw new IllegalArgumentException("此镜头为固定焦点，无法手动调焦");
            r.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF);
            r.set(CaptureRequest.LENS_FOCUS_DISTANCE,Math.max(0,Math.min(max,c.diopters)));
        }
        else{
            int afMode=afModeFor(control,c.singleAf);r.set(CaptureRequest.CONTROL_AF_MODE,afMode);
            if(c.region!=null){
                Integer n=control.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
                if(n!=null&&n>0)r.set(CaptureRequest.CONTROL_AF_REGIONS,new MeteringRectangle[]{
                    c.region
                }
                );
            }else{Integer n=control.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);if(n!=null&&n>0)r.set(CaptureRequest.CONTROL_AF_REGIONS,new MeteringRectangle[]{new MeteringRectangle(control.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE),0)});}
        }
        r.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
    }
    private final Runnable persistControls=()->saveControls();
    private final Runnable applyLatestControls=new Runnable(){public void run(){CameraControls value;synchronized(controlLock){value=pendingControls;pendingControls=null;}try{if(value!=null){if(dual!=null)dual.update(false);else if(session!=null&&repeating!=null){applyControls(repeating,value);session.setRepeatingRequest(repeating.build(),capture,worker);}}}catch(Exception e){error("参数未能应用",e);}synchronized(controlLock){if(pendingControls!=null&&worker!=null&&!cameraWorker.stopping())worker.postDelayed(this,16);else controlQueued=false;}}};
    private void updateControls(){safeRebuild=false;main.removeCallbacks(persistControls);main.postDelayed(persistControls,300);synchronized(controlLock){pendingControls=controls();if(!controlQueued&&worker!=null&&!cameraWorker.stopping()){controlQueued=true;worker.post(applyLatestControls);}}refreshHud();}
    private HandlerThread analysisThread;private Handler analysisWorker;
    private final HdrRouter.Analysis monitorAnalysis=new HdrRouter.Analysis(){
        public int zebraPercent(){return MainActivity.this.zebraPercent;}
        private boolean histogramWanted(){return resumed&&histogramEnabled&&!mainBlack&&!exposureAnalysisPending&&SystemClock.elapsedRealtime()-lastExposureAnalysisAt>=200;}
        public boolean wanted(){return histogramWanted();}
        public void image(byte[] rgba,int width,int height,long timestamp){
            Handler handler=analysisWorker;if(handler==null||!histogramWanted())return;
            exposureAnalysisPending=true;lastExposureAnalysisAt=SystemClock.elapsedRealtime();final int source=activeIndex(),generation=cameraGeneration;final boolean hlg=dynamic!=VideoEncoder.SDR;
            handler.post(()->{try{ExposureAssist.Histogram value=ExposureAssist.histogram(rgba,hlg);if(resumed&&histogramEnabled&&source==activeIndex()&&generation==cameraGeneration){exposureHistogram=value;histogramSource=source;main.post(()->refreshHud());}}finally{exposureAnalysisPending=false;}});
        }
    };
    private void exposureAssistDialog(){
        GlassDialog dialog=new GlassDialog(this,"曝光辅助");
        dialog.row(histogramEnabled?"亮度直方图：开启":"亮度直方图：关闭",histogramEnabled,()->{histogramEnabled=!histogramEnabled;exposureHistogram=null;saveControls();monitorSnapshot();refreshHud();});
        for(int threshold:new int[]{0,75,90,95,100})dialog.row(threshold==0?"斑马纹：关闭":"斑马纹 · "+threshold+"%",zebraPercent==threshold,()->{zebraPercent=threshold;saveControls();monitorSnapshot();refreshHud();});
        dialog.show();
    }
    private Rect visibleSensor(){
        Rect active=chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE),crop=latestNative==null?null:latestNative.get(CaptureResult.SCALER_CROP_REGION);Rect visible=crop==null?new Rect(active):new Rect(crop);if(!visible.intersect(active))visible=new Rect(active);double aspect=(double)videoSize.getWidth()/videoSize.getHeight();if((double)visible.width()/visible.height()>aspect){int w=(int)Math.round(visible.height()*aspect),left=visible.centerX()-w/2;visible.set(left,visible.top,left+w,visible.bottom);}else{int h=(int)Math.round(visible.width()/aspect),top=visible.centerY()-h/2;visible.set(visible.left,top,visible.right,top+h);}return visible;
    }
    private int primarySensorAngle(){return activeIndex()==1&&!frontMirrored()?(2*imageRotation()+90)%360:OrientationMath.sourceAngle(90,activeIndex()==1);}
    private void tapFocus(float x,float y){
        if((camera==null&&dual==null)||busy)return;
        float nx=(x-viewfinder.getX())/viewfinder.getWidth(),ny=(y-viewfinder.getY())/viewfinder.getHeight();
        if(nx<0||nx>1||ny<0||ny>1)return;
        if (activeIndex() == 0 && rearCaptureMirror && fps < 120 && loficMode != 1) {
            if (OrientationMath.portrait(imageRotation())) nx = 1 - nx;
            else ny = 1 - ny;
        }
        float[] mapped=OrientationMath.sensorPoint(nx,ny,primarySensorAngle(),frontMirrored());
        if(focusSensorPoint(mapped[0],mapped[1])){hud.focusX=x;hud.focusY=y;hud.focusTime=SystemClock.elapsedRealtime();refreshHud();}
    }
    private boolean focusSensorPoint(float nx,float ny){
        if((camera==null&&dual==null)||busy||chars==null)return false;Rect active=visibleSensor();
        if(meteringMode==2&&fps<120){Rect sensor=chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);meterX=(active.left+nx*active.width()-sensor.left)/sensor.width();meterY=(active.top+ny*active.height()-sensor.top)/sensor.height();updateControls();}
        if(manualFocus)return false;
        int radius=active.width()/18,cx=active.left+(int)(nx*active.width()),cy=active.top+(int)(ny*active.height());
        int left=Math.max(active.left,Math.min(active.right-2*radius,cx-radius)),top=Math.max(active.top,Math.min(active.bottom-2*radius,cy-radius));
        focusRegion=new MeteringRectangle(new Rect(left,top,left+2*radius,top+2*radius),900);
        singleAf=false;
        CameraControls c=controls();
        worker.post(()->{
            try{
                if(dual!=null){
                    dual.update(true);return;
                }
                if(session==null||repeating==null)return;applyControls(repeating,c);session.setRepeatingRequest(repeating.build(),capture,worker);repeating.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);session.capture(repeating.build(),capture,worker);repeating.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            }
            catch(Exception e){
                error("点击对焦失败",e);
            }
        }
        );
        refreshHud();return true;
    }
    private long lastMetadataBuild;private String lastMetadataSource="";
    private final CameraCaptureSession.CaptureCallback capture=new CameraCaptureSession.CaptureCallback(){
        @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest request,TotalCaptureResult r){
            try{
                if(request.getTag() instanceof Integer&&((Integer)request.getTag()).intValue()!=activeIndex())return;
                lastFrameAt=SystemClock.uptimeMillis();
                latestNative=r;
                String active=String.valueOf(r.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID));
                if(!active.equals(lastPhysical)){
                    lastPhysical=active;main.post(()->{if(rear!=null)rear.lensChanged(rearActiveLens());});
                    if(manualWhiteBalance&&kelvin>=2800&&kelvin<=2900&&physicalId.isEmpty()&&worker!=null)worker.post(()->{try{if(dual!=null)dual.update(false);else if(session!=null&&repeating!=null){applyControls(repeating,controls());session.setRepeatingRequest(repeating.build(),capture,worker);}}catch(Exception ignored){}});
                    if(recording){
                        JSONObject event=new JSONObject();
                        event.put("elapsedMs",SystemClock.elapsedRealtime()-started);
                        event.put("physical",active);
                        event.put("zoom",zoom);
                        lensEvents.put(event);
                    }
                }
                if(dual==null&&Boolean.TRUE.equals(request.getTag())&&encoder!=null){
                    Long clock=r.get(CaptureResult.SENSOR_TIMESTAMP);
                    if(clock!=null)encoder.cameraTimestamp(clock);
                }
                if(recording){
                    Long ts=r.get(CaptureResult.SENSOR_TIMESTAMP);
                    if(ts!=null){
                        if(captureFrames==0)firstTimestamp=ts;
                        lastTimestamp=ts;
                        captureFrames++;
                        captureMeter.add(ts);
                    }
                }
                long sampledAt=SystemClock.uptimeMillis();String source=cameraId+":"+physicalId;
                if(source.equals(lastMetadataSource)&&sampledAt-lastMetadataBuild<100)return;
                lastMetadataBuild=sampledAt;lastMetadataSource=source;
                JSONObject j=new JSONObject();LoficControl.result(r,j);
                Rect crop=r.get(CaptureResult.SCALER_CROP_REGION);
                j.put("crop",crop==null?JSONObject.NULL:crop.flattenToString());
                j.put("eis",r.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE));
                j.put("ois",r.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE));
                j.put("exposureNs",r.get(CaptureResult.SENSOR_EXPOSURE_TIME));
                j.put("aeRegions",String.valueOf(java.util.Arrays.toString(r.get(CaptureResult.CONTROL_AE_REGIONS))));j.put("iso",r.get(CaptureResult.SENSOR_SENSITIVITY));j.put("exposureCompensation",r.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION));
                j.put("focusDiopters",r.get(CaptureResult.LENS_FOCUS_DISTANCE));
                j.put("afState",r.get(CaptureResult.CONTROL_AF_STATE));
                j.put("afMode",r.get(CaptureResult.CONTROL_AF_MODE));
                j.put("awbMode",r.get(CaptureResult.CONTROL_AWB_MODE));
                j.put("physicalCamera",r.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID));
                Float measuredZoom=r.get(CaptureResult.CONTROL_ZOOM_RATIO);j.put("zoomRatio",measuredZoom);
                if(zoomRequestedAt>0&&zoomAppliedAfterMs<0&&measuredZoom!=null&&Math.abs(measuredZoom-zoomRequestedValue)<.025f)zoomAppliedAfterMs=SystemClock.uptimeMillis()-zoomRequestedAt;
                if(zoomRequestedAt>0){j.put("zoomRequested",zoomRequestedValue);j.put("zoomResponseMs",zoomAppliedAfterMs);}
                if(facts!=null){
                    Integer actualWb=r.get(CaptureResult.CONTROL_AWB_MODE),actualColour=r.get(CaptureResult.COLOR_CORRECTION_MODE);boolean appliedManual=Integer.valueOf(3).equals(actualColour)||Integer.valueOf(0).equals(actualWb)||Integer.valueOf(9).equals(actualWb);j.put("colourCorrectionMode",actualColour);j.put("colourTransform",String.valueOf(r.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)));j.put("wbGains",String.valueOf(r.get(CaptureResult.COLOR_CORRECTION_GAINS)));j.put("wbManual",appliedManual);boolean smoothed=manualWhiteBalance&&Integer.valueOf(CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX).equals(actualColour)&&WhiteBalanceSmoother.applies(true,kelvin,physicalId.isEmpty()?lastPhysical:physicalId,chars);j.put("wbInterpolated",smoothed);j.put("wbRequestedKelvin",kelvin);j.put("wbKelvin",smoothed?-1:facts.kelvin(r,appliedManual));
                    j.put("wbKelvinSource",smoothed?"requested value; calibrated gain interpolation; not measured CCT":"native applied frame-control CCT");
                    String lensKey=physicalId.isEmpty()?j.optString("physicalCamera",cameraId):physicalId;CameraFacts optical=lensFacts.get(lensKey);j.put("nativeEquivalentMm",optical==null?facts.equivalentMm:optical.equivalentMm);
                    j.put("kelvinRange",facts.kelvinRange.toString());
                    j.put("nativeNumericWhiteBalance",facts.supportsKelvin);
                }
                j.put("forcedPhysicalId",physicalId);
                JSONObject physicalResults=new JSONObject();
                for(Map.Entry<String,TotalCaptureResult> entry:r.getPhysicalCameraTotalResults().entrySet()){
                    JSONObject pr=new JSONObject();
                    TotalCaptureResult result=entry.getValue();
                    pr.put("crop",String.valueOf(result.get(CaptureResult.SCALER_CROP_REGION)));
                    pr.put("iso",result.get(CaptureResult.SENSOR_SENSITIVITY));
                    pr.put("exposureNs",result.get(CaptureResult.SENSOR_EXPOSURE_TIME));
                    pr.put("focal",result.get(CaptureResult.LENS_FOCAL_LENGTH));
                    physicalResults.put(entry.getKey(),pr);
                }
                j.put("physicalResults",physicalResults);
                lastResult=j;
                long metadataNow=SystemClock.uptimeMillis();
                if(metadataNow-lastTelemetryWrite>500){
                    lastTelemetryWrite=metadataNow;
                    Diagnostics.telemetry(MainActivity.this,j);
                }
                if(metadataNow-lastMetadataDraw>100){
                    lastMetadataDraw=metadataNow;
                    main.post(()->refreshHud());
                }

            }
            catch(Exception ignored){
            }
        }
    }
    ;
    private void toggleRecord(){
        if(busy||cameraWorker.stopping())return;
        if(recording)stopRecording();
        else startRecording();
    }
    private long recordRequestedAt;private JSONObject recordStartup=new JSONObject();
    private void startupStage(String name){try{recordStartup.put(name,SystemClock.elapsedRealtime()-recordRequestedAt);}catch(Exception ignored){}}
    private void startRecording(){
        if(fps<120&&!isFull(videoSize)||fps>120){message("请选择支持的拍摄规格");return;}
        final long buttonAt=SystemClock.elapsedRealtime();
        if(loficMode==1&&activeIndex()==0&&(dynamic!=VideoEncoder.SDR||videoSize.getWidth()!=3840||videoSize.getHeight()!=2160||(fps!=30&&fps!=60))){message("原生LOFIC仅验证主摄4K16:9 SDR 30／60帧。请在设置重新开启LOFIC切至兼容规格，或先关闭LOFIC。");return;}
        if((session==null||camera==null)&&dual==null){
            message("先等待预览就绪。");
            return;
        }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{
                Manifest.permission.RECORD_AUDIO
            }
            ,11);
            return;
        }
        if(VideoEncoder.findEncoder(VideoEncoder.format(videoSize.getWidth(),videoSize.getHeight(),fps,bitrate(),dynamic))==null){
            message("当前画幅／格式／帧率组合不受支持，请调整规格。");
            return;
        }
        lastSaveStatus="";recordRequestedAt=buttonAt;recordStartup=new JSONObject();startupStage("preflightMs");synchronized(mainScreenEvents){mainScreenEvents.clear();}
        lockOrientation();
        busy(true);
        worker.post(()->{
            try{
                baseName="OG_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+"_"+(dynamic==VideoEncoder.DOLBY?"DV":dynamic==VideoEncoder.HLG?"HLG":"SDR");
                ContentValues v=new ContentValues();v.put(MediaStore.Video.Media.DISPLAY_NAME,baseName+".mp4");v.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");v.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/OpenGateLab");v.put(MediaStore.Video.Media.IS_PENDING,1);pendingVideo=getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,v);if(pendingVideo==null)throw new IOException("创建视频失败");RecordingStorage.remember(this,pendingVideo,baseName+".mp4");outputFd=getContentResolver().openFileDescriptor(pendingVideo,"rw");
                int rotation=fps>=120&&activeIndex()==1?OrientationMath.sourceAngle(orientationAtStart,true):orientationAtStart;
                startupStage("filesReadyMs");clipReport=report();encoder=new VideoEncoder(this,outputFd.getFileDescriptor(),videoSize.getWidth(),videoSize.getHeight(),fps,bitrate(),dynamic,true,rotation);
                startupStage("encoderReadyMs");encoder.warmup();encoder.prepareAudio();startupStage("audioPreparedMs");if(!resumed)throw new IllegalStateException("相机已退出");startDualCapture();
            }
            catch(Exception e){
                if(fps>=120&&e instanceof IllegalArgumentException){fps=60;dynamic=activeIndex()==1?VideoEncoder.SDR:rearDynamic;message("该分辨率未开放120帧，已切回60帧");saveControls();refreshSession();return;} abortRecording(e);
            }
        }
        );
    }
    private void stopRecording(){
        if(worker==null)return;
        busy(true);
        worker.post(()->finishRecording(true));
    }
    private boolean diagnosticFinalizeFailure,diagnosticReportFailure;
    void diagnosticReportFailure(boolean enabled){if(!recording&&!busy)diagnosticReportFailure=enabled;}
    void diagnosticFinalizeFailure(boolean enabled){if(!recording&&!busy)diagnosticFinalizeFailure=enabled;}
    private void finishRecording(boolean restart){
        if(!recording)return;
        boolean wasDual=dual!=null;
        recording=false;
        main.post(()->{pausePrompter();screenPolicy.stop();refreshScreenPolicy();});
        main.removeCallbacks(ticker);
        try{
            if(dual!=null){
                RecordingController old=dual;
                dual=null;
                old.close();
                if(rear!=null)rear.recordingMonitor(false);
                clipReport.put("continuousRouting",old.report());
            }
            closeSession();
            encoder.endAudioCapture();
            JSONObject encoded=encoder.finish();
            encoder=null;
            if(diagnosticFinalizeFailure){diagnosticFinalizeFailure=false;throw new IOException("诊断：编码完成后的保存异常");}
            outputFd.close();
            outputFd=null;
            RecordingStorage.publish(this,pendingVideo);
            Uri savedVideo=pendingVideo;pendingVideo=null;
            try{
            if(diagnosticReportFailure){diagnosticReportFailure=false;throw new IOException("诊断：报告生成失败");}
            clipReport.put("mainScreenEvents",screenEventsSnapshot());
            clipReport.put("encoding",encoded);
            clipReport.put("lastCapture",lastResult);
            clipReport.put("captureFrames",captureFrames);
            clipReport.put("lensEvents",lensEvents);
            clipReport.put("captureMaxGapUs",captureMeter.maxGapUs());
            clipReport.put("captureEstimatedMissing",captureMeter.missing());
            clipReport.put("captureFps",captureFrames>1&&lastTimestamp>firstTimestamp?(captureFrames-1)*1e9/(lastTimestamp-firstTimestamp):0);
            MediaMetadataRetriever mm=new MediaMetadataRetriever();
            try{
                mm.setDataSource(this,savedVideo);
                clipReport.put("fileWidth",mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                clipReport.put("fileHeight",mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));clipReport.put("fileRotation",mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                clipReport.put("fileDurationMs",mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                clipReport.put("fileColorStandard",mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_STANDARD));
                clipReport.put("fileColorTransfer",mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER));
                clipReport.put("fileColorRange",mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_RANGE));
            }
            finally{
                mm.release();
            }
            RecordingReportWriter.write(this,clipReport);
            }catch(Exception reportError){Diagnostics.event(this,"SAVE optional report failed "+reportError);notifySave("视频已保存，附加报告未生成");}
            if(lastSaveStatus.isEmpty())lastSaveStatus="视频已保存";
            message("已保存 "+dynamicName()+" · "+videoSize+"\n编码 "+encoded.optInt("videoFrames")+" 帧。");
        }
        catch(Exception e){
            abortRecording(e);
            return;
        }
        finally{
            busy(false);unlockOrientation();
        }
        if(activeIndex()==0&&fps<120)dynamic=rearDynamic;
        if(restart&&resumed)main.post(()->{
            viewfinder.setAlpha(1f);if(wasDual)openCamera();else refreshSession();
        }
        );
    }
    private void abortRecording(Exception e){
        main.post(()->{pausePrompter();screenPolicy.stop();refreshScreenPolicy();});
        unlockOrientation();recording=false;diagnosticFinalizeFailure=false;diagnosticReportFailure=false;main.removeCallbacks(ticker);
        if(dual!=null){RecordingController old=dual;dual=null;try{old.close();}catch(Exception closeError){Diagnostics.event(this,"SAVE close router "+closeError);}if(rear!=null)rear.recordingMonitor(false);}
        try{closeSession();}catch(Exception closeError){Diagnostics.event(this,"SAVE close session "+closeError);}
        // Finalize the muxer before examining or recovering the video.
        if(encoder!=null){VideoEncoder old=encoder;encoder=null;try{old.finish();}catch(Exception finishError){Diagnostics.event(this,"SAVE finalize "+finishError);old.release();}}
        if(outputFd!=null){try{outputFd.close();}catch(Exception ignored){}outputFd=null;}
        String videoStatus=RecordingStorage.recover(this,pendingVideo,baseName+".mp4");pendingVideo=null;
        if(activeIndex()==0&&fps<120)dynamic=rearDynamic;
        String status=videoStatus;
        notifySave(status.isEmpty()?"录制未完成，未产生可保存文件":status);
        Diagnostics.event(this,"SAVE failure "+e+" "+status);busy(false);
        error("录制异常："+(status.isEmpty()?"未产生可保存的文件":status),e);
        if(resumed)main.post(()->{viewfinder.setAlpha(1f);if(camera==null)openCamera();else refreshSession();});
    }
    private JSONObject report()throws Exception{
        JSONObject j=new JSONObject();
        j.put("histogramEnabled",histogramEnabled);j.put("zebraPercent",zebraPercent);j.put("exposureAssistPolicy","monitor only; source signal histogram; zebra never sent to encoder or analysis");j.put("softwareNoiseReductionRequested",noisePreference());j.put("softwareNoiseLens",physicalId);j.put("softwareNoiseReductionEligible",softwareNoiseSupported());j.put("rearDynamic",rearDynamic);j.put("bitrateTier",bitrateTier);j.put("meteringMode",meteringMode);j.put("meterX",meterX);j.put("meterY",meterY);j.put("loficMode",loficMode);j.put("appVersion",getPackageManager().getPackageInfo(getPackageName(),0).versionName);j.put("orientationAtStart",orientationAtStart);j.put("orientationLocked",orientationLocked);
        j.put("startup",recordStartup);j.put("lastError",failure);
        j.put("model",Build.MODEL);
        j.put("build",Build.FINGERPRINT);
        j.put("camera",cameraId);
        j.put("lensMode",lensName());
        j.put("continuousFrontBack",fps<120&&fps!=60&&dynamic==VideoEncoder.SDR&&loficMode!=1);
        j.put("frontMirror",frontMirror&&fps<120);j.put("frontMirrorPreference",frontMirror);j.put("rearCaptureMirror",rearCaptureMirror&&fps<120&&loficMode!=1);
        j.put("physicalId",physicalId);
        j.put("requestedZoom",zoom);
        j.put("activeArray",String.valueOf(chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)));
        j.put("size",videoSize.toString());
        j.put("targetFps",fps);j.put("fieldOfView",fps==60?"4:3 cropped sensor mode":"4:3 full-view mode");
        j.put("dynamic",dynamicName());
        j.put("dynamicProfile",requestedProfile());
        j.put("captureColorPath",dynamic==VideoEncoder.DOLBY?"HLG10 camera + Dolby encoder HDR editing":"native capture");
        j.put("bitrate",bitrate());
        j.put("audio",true);
        j.put("audioPolicy","48kHz stereo capture; AAC-LC 576kbps embedded in video only. Native route checked during capture; no mono duplication.");
        j.put("manualExposure",manualExposure);
        j.put("requestedIso",iso);
        j.put("requestedShutter",shutter);j.put("requestedExposureNs",shutterNs);j.put("manualWhiteBalance",manualWhiteBalance);j.put("requestedKelvin",kelvin);
        j.put("manualFocus",manualFocus);
        j.put("requestedFocusDiopters",focusDiopters);
        j.put("wbMode",awb);
        j.put("wbLock",whiteBalanceLock);
        j.put("rearPreviewRequested",wantRear);
        j.put("autoMainBlack",screenPolicy.enabled());j.put("mainBlackDelayMs",MainScreenPolicy.DELAY_MS);j.put("rearMirror",rearMirror);j.put("rearPreviewRotation",rear==null?-1:rearPreviewRotation(rear.getDisplay()));
        j.put("rearMonitorProfile",dynamic==VideoEncoder.SDR?"native SDR camera / RGB8 SDR EGL monitor":"native HLG10 camera / RGB10A2 BT2020_HLG EGL monitor, identical display path idle and recording");
        j.put("rearDisplayState",rear==null?-1:rear.getDisplay().getState());
        j.put("lastCapture",lastResult);
        j.put("colorPipeline",dynamic==VideoEncoder.SDR?"Camera2 SDR → RGB8 SDR router → encoder":"Camera2 HLG10 → RGB10A2 HLG router → encoder; no LUT");
        j.put("notice","相机返回完整有效阵列不单独证明底层完整视野。色彩标记正确不等于完成色卡校准。");
        return j;
    }
    private void closeSession(){
        repeating=null;
        if(session!=null){
            try{
                session.stopRepeating();
                session.abortCaptures();
            }
            catch(Exception ignored){
            }
            session.close();
            session=null;
        }
        if(previewRouter!=null){HdrRouter old=previewRouter;previewRouter=null;old.release();}
    }
    private void closeCamera(){
        pendingGeneration=-1;
        sessionGeneration++;
        closeSession();
        if(camera!=null){
            camera.close();
            camera=null;
        }
    }
    private final Runnable ticker=new Runnable(){
        public void run(){
            refreshScreenPolicy();refreshHud();
            if(recording&&encoder!=null&&(!encoder.failure().isEmpty()||(dual!=null&&!dual.failure().isEmpty()))){
                stopRecording();
                return;
            }
            if(recording)main.postDelayed(this,250);
        }
    }
    ;
    private boolean rearDisplayKnown,rearDisplayValue;private long rearDisplayChecked;
 private boolean hasRearDisplay(){
 long now=SystemClock.uptimeMillis();
 if(!rearDisplayKnown||now-rearDisplayChecked>2000){rearDisplayChecked=now;rearDisplayKnown=true;rearDisplayValue=scanRearDisplay();}
 return rearDisplayValue;
 }
 private boolean scanRearDisplay(){
  for(Display d:((DisplayManager)getSystemService(DISPLAY_SERVICE)).getDisplays())if(d.getDisplayId()!=Display.DEFAULT_DISPLAY&&(d.getFlags()&Display.FLAG_PRESENTATION)!=0)return true;
  return false;
 }
 private void showRear(){
        if(!rearRequested())return;
        Display selected=null;
        for(Display d:((DisplayManager)getSystemService(DISPLAY_SERVICE)).getDisplays())if(d.getDisplayId()!=Display.DEFAULT_DISPLAY&&(d.getFlags()&Display.FLAG_PRESENTATION)!=0){
            selected=d;
            break;
        }
        if(selected==null){
            setRearWanted(false);
            message("系统没有向此应用开放背屏显示。");
            return;
        }
        try{
            rearLaunching=true;
            Intent intent=new Intent(this,RearPreviewActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            ActivityOptions options=ActivityOptions.makeBasic();
            options.setLaunchDisplayId(selected.getDisplayId());
            Diagnostics.event(this,"REAR launching display="+selected.getDisplayId());
            startActivity(intent,options.toBundle());
            Diagnostics.event(this,"REAR startActivity returned");
            main.postDelayed(()->{
                if(rearRequested()&&(rearLaunching||rear==null||!rear.ready(rearPreviewSize))){
                    Diagnostics.event(this,"REAR timeout host="+(rear!=null));setRearWanted(false);dismissRear();refreshSession();message("系统未建立背屏页面，已恢复主屏录像。");
                }
            }
            ,3500);
        }
        catch(Exception e){
            rearLaunching=false;
            setRearWanted(false);
            rear=null;
            error("背屏页面创建失败",e);
        }
    }
    void appendDisplayState(JSONObject state)throws JSONException{
        state.put("prompterEnabled", prompter.enabled());
        state.put("prompterPlaying", prompter.playing());
        state.put("prompterPosition", prompter.position());
        state.put("prompterFont", prompter.font());
        state.put("prompterSpeed", prompter.speed());
        state.put("saving",(busy&&!recording&&encoder!=null)||cameraWorker.stopping());state.put("cameraStopping",cameraWorker.stopping());state.put("uiMaterial",new JSONObject().put("material","opaque anchored panel").put("cameraReadbackForUi",false).put("windowBlurEnabled",getSystemService(WindowManager.class).isCrossWindowBlurEnabled()));state.put("gripQuarter",gripQuarter);state.put("uiAngle",uiAngle());state.put("menuArea",new JSONArray(new float[]{menuArea().left,menuArea().top,menuArea().right,menuArea().bottom}));state.put("mainDisplayRotation",getDisplay().getRotation());state.put("zoomControlsEnabled",fourCameraMode());state.put("captureZoom",lastResult.opt("zoomRatio"));state.put("capturePhysical",lastResult.opt("physicalCamera"));state.put("captureFocusDiopters",lastResult.opt("focusDiopters"));
        if(!Float.isNaN(rearFocusX))state.put("rearFocusPoint",new JSONArray(new float[]{rearFocusX,rearFocusY}));
        state.put("rearDisplayRotation",rear==null?-1:rear.getDisplay().getRotation());
        state.put("rearPreviewRotation",rear==null?-1:rearPreviewRotation(rear.getDisplay()));
        state.put("rearRotationOverride",rearRotationOverride);state.put("rearMirror",rearMirror);
        state.put("prompterLayoutProgress", prompterProgress);
        state.put("zoomWheelOpacity", hud == null ? 0 : hud.zoomOpacity);
        state.put("rearControlsOpacity", hud == null ? 0 : hud.rearOpacity);
        state.put("histogramOpacity", hud == null ? 0 : hud.histogramOpacity);
        state.put("displayedHistogramSource", hud == null ? -1 : hud.displayedHistogramSource);
        state.put("previewTouchFocusUptimeMs", hud == null ? 0 : hud.focusTime);
        state.put("previewSurfaceVersion", previewSurfaceVersion);
        state.put("cameraCutoutBottom", safeInsets().top);
        RectF frame = cameraLayout().preview;
        state.put("viewfinderRect",new JSONArray(new int[]{Math.round(frame.left),Math.round(frame.top),Math.round(frame.right),Math.round(frame.bottom)}));state.put("dockGeometry",new JSONArray(cameraLayout().dockPoints()));state.put("diagnosticToken",diagnosticToken);state.put("lastError",failure);state.put("lastSaveStatus",lastSaveStatus);state.put("loficAvailable",loficControl!=null&&loficControl.available);state.put("settings",settingsSnapshot());state.put("frontMirror",frontMirror);state.put("orientationLocked",orientationLocked);
        state.put("histogramSource",histogramSource);state.put("histogramAgeMs",SystemClock.elapsedRealtime()-lastExposureAnalysisAt);state.put("histogramEnabled",histogramEnabled);state.put("zebraPercent",zebraPercent);if(exposureHistogram!=null){int[] bins=exposureHistogram.bins;JSONArray counts=new JSONArray();for(int count:bins)counts.put(count);state.put("histogram",new JSONObject().put("bins",counts).put("pixels",exposureHistogram.pixels).put("hlg",exposureHistogram.hlg).put("meanSignal",exposureHistogram.mean));}state.put("mainBlack",mainBlack);state.put("autoMainBlack",screenPolicy.enabled());state.put("recordingElapsedMs",recording?SystemClock.elapsedRealtime()-started:0);
    }
    private JSONObject settingsSnapshot(){JSONObject value=new JSONObject();try{value.put("histogramEnabled",histogramEnabled);value.put("zebraPercent",zebraPercent);value.put("softwareNoiseReduction",softwareNoiseReduction);value.put("softwareNoiseUltra",softwareNoiseUltra);value.put("softwareNoiseTele",softwareNoiseTele);value.put("softwareNoiseCurrent",noisePreference());value.put("rearDynamic",rearDynamic);value.put("bitrateTier",bitrateTier);value.put("bitrate",bitrate());value.put("meteringMode",meteringMode);value.put("meterX",meterX);value.put("meterY",meterY);value.put("loficMode",loficMode);value.put("camera",cameraId);value.put("physical",physicalId);value.put("rearLens",rearLens);value.put("zoom",zoom);value.put("rearZoom",activeIndex()==0?zoom:rearZoom);value.put("rearWanted",wantRear);value.put("dynamic",dynamic);value.put("width",videoSize.getWidth());value.put("height",videoSize.getHeight());value.put("fps",fps);value.put("manualExposure",manualExposure);value.put("iso",iso);value.put("shutterNs",shutterNs);value.put("exposureCompensation",exposureCompensation);value.put("manualFocus",manualFocus);value.put("focus",focusDiopters);value.put("manualWhiteBalance",manualWhiteBalance);value.put("kelvin",kelvin);value.put("wbLock",whiteBalanceLock);value.put("grid",grid);value.put("sound",true);value.put("frontMirror",frontMirror);value.put("rearCaptureMirror",rearCaptureMirror);value.put("rearMirror",rearMirror);value.put("rearRotation",rearRotationOverride);value.put("autoMainBlack",screenPolicy.enabled());}catch(Exception ignored){}return value;}
    boolean rearRequested(){return wantRear&&activeIndex()==0;}
    boolean rearMonitorActive(){return rearRequested()&&rearRendering&&rear!=null&&rear.ready(rearPreviewSize);}
    private boolean previewReady(){return !cameraWorker.stopping()&&!busy&&((camera!=null&&session!=null)||(recording&&dual!=null));}
    private void monitorSnapshot(){Diagnostics.state(this,busy,recording,previewReady(),cameraId,fps);}
    private void rearMonitorFailed(String error){if(!wantRear||rear==null)return;rearRendering=false;setRearWanted(false);Diagnostics.event(this,"REAR monitor stopped "+error);detachRearMonitor(()->dismissRear());message(recording?"背屏监看中断，视频仍在录制。":"背屏监看中断，请重新开启。");monitorSnapshot();refreshHud();}
    void rearAttached(RearPreviewActivity activity){Diagnostics.event(this,"REAR attached display="+activity.getDisplay().getDisplayId());rear=activity;rearLaunching=false;activity.lensChanged(rearActiveLens());maybeBuildSession();if(pendingGeneration<0)attachRearMonitor();}
    void rearSurfaceChanged(){if(pendingGeneration>=0)maybeBuildSession();else attachRearMonitor();}
    void rearSurfaceLost(RearPreviewActivity activity){if(rear==activity)detachRearMonitor(null);}
    private void attachRearMonitor(){main.removeCallbacks(rearAttachCheck);if(!resumed||!rearRequested()||rear==null||!rear.ready(rearPreviewSize)||worker==null)return;final RearPreviewActivity host=rear;if(!host.bindingReady()){main.postDelayed(rearAttachCheck,60);return;}Surface target=host.recordingSurface();int angle=rearPreviewRotation(host.getDisplay());worker.post(()->{java.util.function.Consumer<Boolean> result=ok->main.post(()->{if(rear==host)rearRendering=ok;refreshScreenPolicy();if(!ok&&rear==host){setRearWanted(false);dismissRear();message("背屏未能显示，录像继续保留。");}monitorSnapshot();refreshHud();});if(dual!=null)dual.rear(target,angle,result);else if(previewRouter!=null)previewRouter.rear(target,angle,result);});}
    private void detachRearMonitor(Runnable done){rearRendering=false;refreshScreenPolicy();if(dual!=null)dual.suspendRear();if(previewRouter!=null)previewRouter.suspendRear();monitorSnapshot();if(worker==null){if(done!=null)done.run();return;}worker.post(()->{java.util.function.Consumer<Boolean> finish=ok->{if(done!=null)main.post(done);};if(dual!=null)dual.rear(null,0,finish);else if(previewRouter!=null)previewRouter.rear(null,0,finish);else if(done!=null)main.post(done);});}
    private void toggleRear(){if(activeIndex()==1)return;if(busy&&encoder!=null)return;setRearWanted(!wantRear);saveControls();if(wantRear){if(rear==null&&!rearLaunching)showRear();else attachRearMonitor();}else detachRearMonitor(()->dismissRear());monitorSnapshot();refreshHud();}
    int rearPreviewRotation(Display display){return rearRotationOverride>=0?rearRotationOverride:OrientationMath.rearImageRotation(orientationLocked?((450-orientationAtStart)%360)/90:gripQuarter,display.getRotation());}
    void rearClosed(RearPreviewActivity activity){if(rear!=activity)return;Diagnostics.event(this,"REAR closed wanted="+wantRear+" recording="+recording);rear=null;rearLaunching=false;setRearWanted(false);rearRendering=false;detachRearMonitor(null);refreshHud();}
    private void dismissRear(){
        Diagnostics.event(this,"REAR dismiss");
        rearLaunching=false;
        if(rear!=null){
            RearPreviewActivity old=rear;
            rear=null;
            old.finish();
        }
    }
    private void choose(String title,String[] labels,int selected,java.util.function.IntConsumer action){
        GlassDialog dialog=new GlassDialog(this,title);
        for(int i=0;i<labels.length;i++){
            final int index=i;
            dialog.row(labels[i],i==selected,()->{
                action.accept(index);refreshHud();
            }
            );
        }
        dialog.show();
    }
    private void rangeDialog(){
        if(activeIndex()==1||recording||busy)return;ArrayList<String> names=new ArrayList<>();ArrayList<Integer> values=new ArrayList<>();
        DynamicRangeProfiles dr=chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);boolean hlgCapture=dr!=null&&dr.getSupportedProfiles().contains(DynamicRangeProfiles.HLG10);
 for(int mode:new int[]{VideoEncoder.SDR,VideoEncoder.DOLBY,VideoEncoder.HLG}){if(mode!=VideoEncoder.SDR&&!hlgCapture)continue;if(!VideoEncoder.encodable(videoSize.getWidth(),videoSize.getHeight(),fps,bitrateFor(mode),mode))continue;if(mode==VideoEncoder.HLG&&values.contains(VideoEncoder.DOLBY))continue;values.add(mode);names.add(mode==VideoEncoder.SDR?"SDR":mode==VideoEncoder.DOLBY?fps==60?"杜比视界 · 60帧":"杜比视界":"HLG10 HDR");}
        choose("格式",names.toArray(new String[0]),values.indexOf(dynamic),index->{dynamic=rearDynamic=values.get(index);saveControls();refreshSession();});
    }
    private boolean highSpeedOk(String id,Size size){
 if(id==null||id.isEmpty()||size==null)return false;
 try{CameraCharacteristics c=manager.getCameraCharacteristics(id);return VideoEncoder.encodable(size.getWidth(),size.getHeight(),120,120000000,VideoEncoder.SDR)&&(HighSpeedCatalog.advertised(c,size)||HighSpeedCatalog.targetFps(c,120));}catch(Exception ignored){return false;}
 }
 private boolean lensSupports120(String id){if(id==null||id.isEmpty())return false;try{CameraCharacteristics c=manager.getCameraCharacteristics(id);StreamConfigurationMap map=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);if(map!=null)for(Size size:map.getHighSpeedVideoSizes()){android.util.Range<Integer>[] ranges=map.getHighSpeedVideoFpsRangesFor(size);if(ranges==null||ranges.length==0)return true;for(android.util.Range<Integer> r:ranges)if(r.getLower()<=120&&r.getUpper()>=120)return true;}}catch(Exception ignored){}return false;}
 private String activeLensId(){return activeIndex()==1?"1":(physicalId.isEmpty()?LensSet.id(LensSet.MAIN):physicalId);}
 private String highSpeedLens(){if(activeIndex()==1)return "1";if(!physicalId.isEmpty())return physicalId;String main=LensSet.id(LensSet.MAIN);if(main!=null)return main;String last=lastResult.optString("physicalCamera","");return last.isEmpty()?"2":last;}
    void diagnosticState(String token){Diagnostics.enableFor(120000);diagnosticToken=token;monitorSnapshot();}
    void diagnosticHighSpeed(String lens,int width,int height){if(recording||busy)return;probingHighSpeed=true;cameraId="1".equals(lens)?"1":"0";physicalId="1".equals(lens)?"":lens;rearLens=physicalId;zoom=zoomTarget=1;videoSize=new Size(width,height);dynamic=VideoEncoder.SDR;fps=120;loficMode=0;openCamera();}
    private boolean supports(Size size,int rate){
        try{
            if(rate==120){if(!lensSupports120(activeLensId())||!lensSupports120(highSpeedLens()))return false;String id=highSpeedLens();CameraCharacteristics c=manager.getCameraCharacteristics(id);return dynamic==VideoEncoder.SDR&&VideoEncoder.encodable(size.getWidth(),size.getHeight(),120,120000000,VideoEncoder.SDR)&&(HighSpeedCatalog.advertised(c,size)||HighSpeedCatalog.targetFps(c,120));}
 if(!isFull(size)||rate>60)return false;
                       // A 4:3 buffer at 60 fps is not evidence of full sensor readout.
            // Front-camera field comparison shows a ~1.33x crop at 60 fps.

            StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            long min=map.getOutputMinFrameDuration(MediaRecorder.class,size);
            // This exact ROM advertises 33 ms for 4K although actual PRIVATE
            // HLG streams from all four cameras deliver 60 fps. Keep the
            // exception device/build/size specific; still check AE and encoder.
            // 4:3 60 fps is intentionally labelled cropped. Only this
            // measured device and ROM get the advertised-duration exception.
            boolean verified4k60=rate==60&&(size.equals(new Size(2880,2160))||size.equals(new Size(1440,1080)))
                &&"pandora".equals(Build.DEVICE)&&"OS4.0.6.0.XBLCNXM".equals(Build.VERSION.INCREMENTAL);
           
            if(rate!=60&&min>0&&min>1000000000L/rate+1000)return false;
            Range<Integer>[] ranges=chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            boolean hasRange=false;
            if(ranges!=null)for(Range<Integer> range:ranges)if(range.getLower()==rate&&range.getUpper()==rate)hasRange=true;
            if(rate!=60){
                CameraCharacteristics other=manager.getCameraCharacteristics("1");
                boolean fixed=false;
                for(Range<Integer> f:other.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))if(f.getLower()==rate&&f.getUpper()==rate)fixed=true;
                if(!fixed)return false;
            }
            return hasRange&&VideoEncoder.findEncoder(VideoEncoder.format(size.getWidth(),size.getHeight(),rate,(int)Math.max(12000000L,Math.min(120000000L,(long)size.getWidth()*size.getHeight()*rate/5)),dynamic))!=null;
        }
        catch(Exception e){
            return false;
        }
    }
    private String sizeName(Size size){return qualityName(size)+" · "+size.getWidth()+"×"+size.getHeight();}
 private boolean is43(Size size){return Math.abs((double)size.getWidth()/size.getHeight()-4/3.0)<0.02;}
  private String qualityName(Size size){int w=size.getWidth();String tier=w>=3840?"4K":w>=2880?"2.8K":w>=1920?"1.9K":w>=1280?"1.2K":"720P";return tier;}
    private String qualityLabel(){return qualityName(videoSize);}
    private ArrayList<Size> resolutionChoices(){
    ArrayList<Size> choices=new ArrayList<>();
    addTier(choices,new Size[]{new Size(4096,3072),new Size(4080,3072),new Size(3840,2880)});
    addTier(choices,new Size[]{new Size(2880,2160),new Size(3072,2304)});addTier(choices,new Size[]{new Size(1920,1440),new Size(1600,1200)});addTier(choices,new Size[]{new Size(1280,960),new Size(1440,1080)});
    return choices;
  }
  private void addTier(ArrayList<Size> choices,Size[] tier){
    for(Size spec:tier)if(sizes.contains(spec)&&!choices.contains(spec)){choices.add(spec);break;}
  }
  private void sizeDialog(){if(recording||busy)return;GlassDialog dialog=new GlassDialog(this,"分辨率");for(Size size:resolutionChoices())dialog.row(sizeName(size),size.equals(videoSize),"aspect_ratio",()->{videoSize=size;if(!supports(size,fps)){fps=30;dynamic=activeIndex()==1?VideoEncoder.SDR:rearDynamic;}saveControls();refreshSession();});dialog.show();}
  private Size sixtySize(){if(sizes.contains(videoSize)&&supports(videoSize,60))return videoSize;for(Size preferred:resolutionChoices())if(supports(preferred,60))return preferred;for(Size size:sizes)if(size.getWidth()*3==size.getHeight()*4&&supports(size,60))return size;return null;}
 private ArrayList<Size> highSpeedSizes(){
    ArrayList<Size> out=new ArrayList<>();boolean front=activeIndex()==1;String id=highSpeedLens();if(!lensSupports120(activeLensId())||!lensSupports120(id))id=front?"1":null;
    try{CameraCharacteristics c=manager.getCameraCharacteristics(id==null?highSpeedLens():id);StreamConfigurationMap map=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);java.util.LinkedHashSet<Size> set=new java.util.LinkedHashSet<>();if(map!=null){for(Size s:map.getHighSpeedVideoSizes())set.add(s);if(HighSpeedCatalog.targetFps(c,120))for(Size s:map.getOutputSizes(MediaRecorder.class))set.add(s);}
    for(Size size:set)if(size.getWidth()>=size.getHeight()&&size.getWidth()<=3200&&VideoEncoder.encodable(size.getWidth(),size.getHeight(),120,120000000,VideoEncoder.SDR)&&(HighSpeedCatalog.advertised(c,size)||HighSpeedCatalog.targetFps(c,120)))out.add(size);
    out.sort((a,b)->Long.compare((long)b.getWidth()*b.getHeight(),(long)a.getWidth()*a.getHeight()));
    if(front){Size best=null;for(Size size:out)if(size.getWidth()==1280&&size.getHeight()==720){best=size;break;}out=new ArrayList<>();if(best!=null)out.add(best);}
    else{Size best=null;for(Size size:out)if(size.getWidth()==2880&&size.getHeight()==2160){best=size;break;}if(best==null&&!out.isEmpty())best=out.get(0);out=new ArrayList<>();if(best!=null)out.add(best);}}catch(Exception ignored){}
    return out;
  }
  private Size highSpeedSize(){ArrayList<Size> all=highSpeedSizes();return all.isEmpty()?null:all.get(0);}
 private void fpsDialog(){if(recording||busy)return;GlassDialog dialog=new GlassDialog(this,"帧率");Size crop60=supports(videoSize,60)?videoSize:sixtySize();ArrayList<Size> highs=highSpeedSizes();
 for(int rate:new int[]{24,30,60}){Size pick=rate==60?(crop60!=null?crop60:null):(supports(videoSize,rate)?videoSize:null);if(pick==null)for(Size option:resolutionChoices())if(supports(option,rate)){pick=option;break;}if(pick==null)continue;final Size chosen=pick;dialog.row(rate==60?"60 fps · 4:3 · "+sizeName(chosen):rate+" fps · "+sizeName(chosen),fps==rate&&chosen.equals(videoSize),()->{fps=rate;videoSize=chosen;dynamic=activeIndex()==1?VideoEncoder.SDR:rearDynamic;saveControls();refreshSession();});}
 for(Size size:highs)dialog.row("120 fps · "+sizeName(size)+" · SDR",fps==120&&size.equals(videoSize),()->{fps=120;videoSize=size;dynamic=VideoEncoder.SDR;loficMode=0;saveControls();refreshSession();});
 dialog.show();}
    private String stabilizationLabel(){
 CameraCharacteristics c=controlChars!=null?controlChars:chars;if(c==null)return "防抖 · EIS／OIS";
 int[] eis=c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);int[] ois=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);boolean e=false,o=false;if(eis!=null)for(int m:eis)if(m!=CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)e=true;if(ois!=null)for(int m:ois)if(m!=CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)o=true;
 return "防抖 · "+(eis==null?"EIS 无":e?"EIS 开":"EIS 不可用")+" ／ "+(ois==null?"OIS 无":o?"OIS 开":"OIS 不可用");
 }
 private void infoDialog(String title,String body){GlassDialog d=new GlassDialog(this,title).tall(true);TextView t=new TextView(this);t.setText(body);t.setTextSize(13);t.setTextColor(Color.WHITE);t.setPadding(dp(8),dp(8),dp(8),dp(12));t.setLineSpacing(dp(3),1f);d.content(t);d.show();}
 private void isoDialog(){if(fps>=120){message("120帧使用系统高速自动对焦、曝光和白平衡");return;}if(chars==null)return;Range<Integer> range=chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);if(range==null)return;double initial=manualExposure?iso:lastResult.optInt("iso",iso);PrecisionSheet.show(this,"感光度 ISO",range.getLower(),range.getUpper(),range.clamp((int)initial),1,true,"ISO",v->"ISO "+Math.round(v),v->{if(!manualExposure)shutterNs=lastResult.optLong("exposureNs",shutterNs);manualExposure=true;iso=range.clamp((int)Math.round(v));updateControls();},()->{manualExposure=false;updateControls();},!manualExposure,()->"实际：ISO "+lastResult.optInt("iso",0));}
    private String shutterText(long ns){if(ns<=0)return "测量中";return "1/"+PrecisionSheet.number(1000000000.0/ns)+" 秒";}
    private void shutterDialog(){if(fps>=120){message("120帧使用系统高速自动对焦、曝光和白平衡");return;}if(chars==null)return;Range<Long> limits=chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);if(limits==null)return;double maxDenominator=1000000000.0/limits.getLower(),initial=1000000000.0/(manualExposure?shutterNs:lastResult.optLong("exposureNs",shutterNs));PrecisionSheet.show(this,"快门",fps,maxDenominator,Math.max(fps,initial),1,true,"快门",v->"1/"+PrecisionSheet.number(v),v->{if(!manualExposure)iso=lastResult.optInt("iso",iso);manualExposure=true;shutterNs=Math.min(1000000000L/fps,Math.round(1000000000.0/v));shutter=(int)Math.round(v);updateControls();},()->{manualExposure=false;updateControls();},!manualExposure,()->"实际："+shutterText(lastResult.optLong("exposureNs",0)));}
    private void focusDialog(){
        if(fps>=120){message("120帧使用系统高速自动对焦、曝光和白平衡");return;}
        Float max=chars==null?null:chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        if(max==null||max<=0){message("此镜头未公开手动对焦。");return;}
        double initial=manualFocus?focusDiopters:lastResult.optDouble("focusDiopters",focusDiopters);
        PrecisionSheet.show(this,"对焦",0,max,initial,Math.max(.01,max/200.0),false,"对焦",v->v<.01?"∞":String.format(Locale.US,"%.2f D",v),v->{manualFocus=true;singleAf=false;focusDiopters=(float)v;updateControls();},()->{manualFocus=false;singleAf=false;focusRegion=null;updateControls();},!manualFocus,()->{double v=lastResult.optDouble("focusDiopters",0);return "实际："+(v<.01?"∞":String.format(Locale.US,"%.2f D",v));},()->lastResult.optDouble("focusDiopters",Double.NaN));
    }
    private void awbPresetDialog(){
 CameraCharacteristics c=controlChars!=null?controlChars:facts==null?chars:facts.characteristics;if(c==null)return;
 int[] modes=c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES);if(modes==null||modes.length==0){message("此镜头没有公开白平衡模式。");return;}
 int[] presets={1,2,3,4,5,6,7,8,9};String[] labels={"自动","白炽灯","荧光灯","暖白荧光灯","冷白荧光灯","日光","阴天","阴影","暮光"};
 ArrayList<Integer> values=new ArrayList<>();ArrayList<String> names=new ArrayList<>();
 for(int i=0;i<presets.length;i++)for(int mode:modes)if(mode==presets[i]){values.add(mode);names.add(labels[i]);break;}
 GlassDialog dialog=new GlassDialog(this,"白平衡");
 for(int i=0;i<values.size();i++){int value=values.get(i);dialog.row(names.get(i),!manualWhiteBalance&&wbPreset==value,()->{manualWhiteBalance=false;whiteBalanceLock=false;wbPreset=value;updateControls();saveControls();});}
 dialog.show();
 }
 private void wbDialog(){if(fps>=120){message("120帧使用系统高速自动对焦、曝光和白平衡");return;}if(facts==null){return;}if(!facts.supportsKelvin){awbPresetDialog();return;}
 if(!whiteBalanceLock&&!manualWhiteBalance&&wbPreset!=CaptureRequest.CONTROL_AWB_MODE_AUTO){awbPresetDialog();return;}
 Range<Integer> range=facts.kelvinRange;int measured=lastResult.optInt("wbKelvin",kelvin);PrecisionSheet.show(this,"白平衡",range.getLower(),range.getUpper(),range.clamp(manualWhiteBalance?kelvin:Math.max(range.getLower(),measured)),1,false,"色温（K）",v->Math.round(v)+" K",v->{manualWhiteBalance=true;whiteBalanceLock=false;kelvin=range.clamp((int)Math.round(v));wbPreset=1;updateControls();},()->{manualWhiteBalance=false;whiteBalanceLock=false;wbPreset=1;updateControls();},!manualWhiteBalance,()->{if(lastResult.optBoolean("wbInterpolated"))return "设定：≈"+kelvin+" K · 平滑";int value=lastResult.optInt("wbKelvin",-1);return "实际："+(value>0?value+" K":"测量中")+(lastResult.optBoolean("wbManual")?" · 手动":" · 自动");});}
    private void moreDialog(){GlassDialog dialog=new GlassDialog(this,"").tall(true);dialog.row("提词器模式", prompter.enabled(), this::togglePrompterMode);
        dialog.row("后置自拍镜像", rearCaptureMirror, () -> setRearCaptureMirror(!rearCaptureMirror));
 if(!hasRearDisplay())dialog.row("相册", false, this::openGallery);
        dialog.navigationRow("直方图与斑马纹",histogramEnabled||zebraPercent>0,()->exposureAssistDialog());dialog.navigationRow("码率 · "+(bitrate()/1000000)+" Mbps",false,()->bitrateDialog());dialog.row("九宫格",grid,()->{grid=!grid;saveControls();refreshHud();});dialog.row(stabilizationLabel(),stabilization,()->{stabilization=!stabilization;saveControls();updateControls();refreshHud();});dialog.row("前置镜像",frontMirror,()->setFrontMirror(!frontMirror));dialog.navigationRow("测光",false,()->meteringDialog());if(hasRearDisplay())dialog.navigationRow("背屏",false,()->rearPreviewDialog());dialog.navigationRow("主屏显示",screenPolicy.enabled(),screenPolicy.enabled()?"screen_lock_portrait":"screen_unlock_portrait",()->mainScreenDialog());dialog.show();}

    private void openGallery(){
  Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
  try{startActivity(intent);}
  catch(Exception e){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("content://media/internal/images/media")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception ignored){message("没有找到相册应用。");}}
  }
  private void bitrateDialog(){if(recording||busy){message("请在录制前选择码率");return;}GlassDialog dialog=new GlassDialog(this,"录像码率");int[] tiers=bitrateTiers();String[] labels={"最高允许","高画质","标准画质","节省空间"};for(int i=0;i<tiers.length;i++){final int choice=i;dialog.row(labels[Math.min(i,3)]+" · "+(tiers[i]/1000000)+" Mbps",bitrateTier==i,()->{bitrateTier=choice;saveControls();monitorSnapshot();refreshHud();});}dialog.show();}
    private void meteringDialog(){if(manualExposure&&fps<120){message("手动ISO／快门时，测光不改变曝光；请先切回自动曝光");return;}if(fps>=120){message("120帧目前使用系统自动测光");return;}GlassDialog dialog=new GlassDialog(this,"测光模式");for(int mode=0;mode<3;mode++){final int selected=mode;dialog.iconRow(MeteringControl.label(mode)+(mode==2?" · 点选画面":""),meteringMode==mode,mode,()->{meteringMode=selected;updateControls();});}dialog.show();}




    void selectLofic(int value){if(recording||busy)return;if(loficControl==null||!loficControl.available){message("系统未开放LOFIC录像控制");return;}if(value==1&&fps>=120){message("LOFIC请在30或60帧模式使用");return;}loficMode=value;boolean changed=false;if(value==1){dynamic=rearDynamic=VideoEncoder.SDR;videoSize=new Size(3840,2160);if(fps!=30&&fps!=60)fps=30;}if(value==1){String mainLens=LensSet.id(LensSet.MAIN);if(mainLens==null)mainLens="2";rearLens=mainLens;rearZoom=1;if(activeIndex()==0){changed=true;physicalId=mainLens;zoom=zoomTarget=1;if(changed){focusRegion=null;manualFocus=false;singleAf=false;}}}saveControls();if(changed)openCamera();else refreshSession();}


    private void startDualCapture(){
        try{
            String rearPhysical=activeIndex()==0?physicalId:rearLens;
            int initial=activeIndex();
            cameraGeneration++;
            CameraDevice readyCamera=null;
            if(camera!=null&&fps<120&&!(loficMode==1&&initial==0)){
                pendingGeneration=-1;sessionGeneration++;closeSession();readyCamera=camera;camera=null;
            }else closeCamera();
            if(rear!=null)rear.recordingMonitor(true);
            startupStage("cameraRestartMs");Diagnostics.event(this,"DUAL starting rearPhysical="+rearPhysical);
            DualRecorder.Host captureHost=new DualRecorder.Host(){
                public void controls(int index,CaptureRequest.Builder request,CameraCharacteristics capabilities){
                    CameraControls values=MainActivity.this.controls();if(fps>=120){values.exposure=false;values.focus=false;values.manualWb=false;values.singleAf=false;values.region=null;}if(index!=activeIndex()){
                        values.exposure=false;values.focus=false;values.singleAf=false;values.region=null;values.metering=0;
                    }
                    applyControls(request,values,capabilities,index==0?rearPhysical:"",index==activeIndex()?zoom:(index==0?rearZoom:1f));
                }
                public void started(){
                    startupStage("buttonToSavedVideoMs");Diagnostics.event(MainActivity.this,"DUAL started");if(!resumed)return;captureFrames=0;captureMeter=new FrameMeter(fps);firstTimestamp=0;lastTimestamp=0;lensEvents=new JSONArray();lastPhysical="";started=SystemClock.elapsedRealtime();recording=true;busy(false);main.post(()->{
                        if (!recording) return;
                        prompter.recordingStarted();refreshPrompter();
                        screenPolicy.begin(started);showActivePreview();refreshScreenPolicy();main.post(ticker);message(loficMode==1&&activeIndex()==0?"原生LOFIC试验 · 主摄4K16:9 · SDR":fps>=120?"120帧 · 单镜头 · SDR":dynamic==VideoEncoder.SDR?"连续录制 · 前后摄保持开启 · SDR":"后置单镜头 · "+dynamicName());
                    }
                    );
                }
                public void failed(Exception e){
                    Diagnostics.event(MainActivity.this,"DUAL failed "+e);if(resumed)worker.post(()->{
                        if(encoder!=null)abortRecording(e);
                    }
                    );
                }
            }
            ;
            if(loficMode==1&&activeIndex()==0){if(dynamic!=VideoEncoder.SDR||videoSize.getWidth()!=3840||videoSize.getHeight()!=2160||(fps!=30&&fps!=60))throw new IllegalArgumentException("原生LOFIC目前仅支持4K16:9 SDR 30／60帧，请先调整格式或关闭LOFIC");dual=new LoficRecorder(manager,worker,captureHost,capture,encoder,videoSize.getWidth(),videoSize.getHeight(),fps,initial,rearPhysical,viewfinder.getHolder().getSurface(),rear==null?null:rear.recordingSurface(),rear==null?0:rearPreviewRotation(rear.getDisplay()),orientationAtStart,false);}
            else if(fps>=120){dual=new HighSpeedRecorder(manager,worker,captureHost,capture,encoder,videoSize.getWidth(),videoSize.getHeight(),initial,rearPhysical,viewfinder.getHolder().getSurface(),rear==null?null:rear.recordingSurface(),rear==null?0:rearPreviewRotation(rear.getDisplay()),orientationAtStart,false);}
            else dual=new DualRecorder(manager,worker,captureHost,capture,encoder,videoSize.getWidth(),videoSize.getHeight(),fps,dynamic,initial,rearPhysical,new Surface[]{
                viewfinder.getHolder().getSurface(),null
            }
            ,new Surface[]{
                rear==null?null:rear.recordingSurface(),null
            }
            ,rear==null?0:rearPreviewRotation(rear.getDisplay()),orientationAtStart,frontMirror,rearCaptureMirror,diagnosticSolo||fps==60||dynamic!=VideoEncoder.SDR,readyCamera);dual.analysis(monitorAnalysis);if(dual instanceof DualRecorder)((DualRecorder)dual).noiseReduction(noisePreference()&&softwareNoiseSupported());dual.mirrorRear(rearMirror);dual.monitorErrors(error->main.post(()->rearMonitorFailed(error)));
        }
        catch(Exception e){
            abortRecording(e);
        }
    }
    private void syncRearForLens(){if(activeIndex()==1){detachRearMonitor(()->{if(activeIndex()==1)dismissRear();else if(wantRear)attachRearMonitor();});}else if(wantRear){if(rear==null&&!rearLaunching)showRear();else attachRearMonitor();}refreshScreenPolicy();}
    private void showActivePreview(){
        placePrompter();
        if(activeIndex()==0)syncRearForLens();
        viewfinder.setAlpha(mainBlack?0f:1f);
        if(rear!=null)rear.fit();
        monitorSnapshot();
        refreshHud();
    }
    private void flipCamera(){
        stopVolumeZoom();cancelVolumeZoomAnimation();zoomTarget=zoom;if(busy)return;
        if(recording&&loficMode==1&&activeIndex()==1){message("切入后置原生LOFIC需重新建立采集，请先停止录像再切换");return;}
        if(recording&&dual==null){
            message("原生直录模式无法中途切换；连续前后模式可在录制中切换。");
            return;
        }
        int next=1-activeIndex();if(dual!=null&&!dual.canSelect(next)){message(dynamic==VideoEncoder.SDR?(loficMode==1?"原生LOFIC使用主摄单镜头，请先停止后切换":fps==60?"60帧裁切录像请先停止，再切换前后摄":"120帧模式请先停止录制再切换镜头"):"前置仅保留SDR；杜比录像请先停止后再切换");return;}if(!recording&&dual==null){if(next==1){rearDynamic=dynamic;dynamic=VideoEncoder.SDR;}else dynamic=fps>=120?VideoEncoder.SDR:rearDynamic;}
        if(next==1){
            rearLens=physicalId;
            rearZoom=zoom;
            zoom=zoomTarget=1f;
        }
        else zoom=zoomTarget=rearZoom;
        if(next==1){if(dual!=null)dual.suspendRear();if(previewRouter!=null)previewRouter.suspendRear();}
        cameraId=String.valueOf(next);
        if(next==1)syncRearForLens();
        physicalId=next==0?rearLens:"";applySoftwareNoise();
        focusRegion=null;
        manualFocus=false;
        singleAf=false;
        saveControls();
        if(dual!=null){
            worker.post(()->{
                try{
                    logicalChars=manager.getCameraCharacteristics(cameraId);chars=manager.getCameraCharacteristics(physicalId.isEmpty()?cameraId:physicalId);controlChars=null;facts=new CameraFacts(physicalId.isEmpty()?cameraId:physicalId,chars,logicalChars);lensFacts.put(facts.id,facts);dual.select(next);main.post(()->showActivePreview());
                }
                catch(Exception e){
                    abortRecording(e);
                }
            }
            );
        }
        else openCamera();
    }
    private void setRearCaptureMirror(boolean value) {
        if (busy || recording) {
            Toast.makeText(this, "请在开始录像前设置后置自拍镜像", Toast.LENGTH_SHORT).show();
            return;
        }
        if (fps >= 120 || loficMode == 1) {
            Toast.makeText(this, "当前实验模式使用真实左右", Toast.LENGTH_SHORT).show();
            return;
        }
        rearCaptureMirror = value;
        saveControls();
        if (previewRouter != null) previewRouter.mirrorRearCapture(value);
        monitorSnapshot();
    }

    PrompterSession prompterSession() {
        return prompter;
    }

    void refreshPrompter() {
        if (prompterPanel != null) {
            updatePrompterMode();
            prompterPanel.refresh(!mainBlack && (prompterMode || prompterLayoutAnimator != null));
        }
        if (rear != null) rear.refreshPrompter();
    }

    private void pausePrompter() {
        if (prompter == null) return;
        prompter.pause();
        refreshPrompter();
    }

    private void togglePrompterMode() {
        if (prompter.enabled()) prompter.hide();
        else if (prompter.script().isEmpty()) {
            openPrompterSettings();
            return;
        } else prompter.show();
        refreshPrompter();
    }

    private void openPrompterSettings() {
        if (!frontResumed || isFinishing() || isDestroyed()) return;
        if (prompterSettings != null && prompterSettings.isShowing()) return;
        prompterSettings = PrompterSettings.show(this, prompter, this::refreshPrompter);
    }

    private void placePrompter() {
        if (prompterPanel == null || root.getWidth() == 0 || root.getHeight() == 0) return;
        CameraLayout layout = cameraLayout(1f);
        RectF bounds = new RectF(layout.preview);
        float clearance = dp(6);
        bounds.top = Math.max(bounds.top + clearance, safeInsets().top + clearance);
        if (zoomAllowed() && layout.zoom.top > bounds.top + dp(136)) {
            bounds.bottom = layout.zoom.top - clearance;
        }
        if (bounds.isEmpty()) return;
        boolean sideways = (gripQuarter & 1) != 0;
        float thickness = Math.min(dp(sideways ? 176 : 196),
                (sideways ? bounds.width() : bounds.height()) * .65f);
        float span = Math.min(dp(370), (sideways ? bounds.height() : bounds.width()) * .84f);
        RectF area;
        if (sideways) {
            float left = gripQuarter == 1 ? bounds.right - clearance - thickness
                    : bounds.left + clearance;
            area = new RectF(left, bounds.top, left + thickness, bounds.top + span);
        } else {
            area = new RectF(bounds.centerX() - span / 2, bounds.top,
                    bounds.centerX() + span / 2, bounds.top + thickness);
        }
        prompterPanel.placeMain(area, bounds, gripQuarter);
    }

    private void setFrontMirror(boolean value){if(fps>=120){message("前置120帧使用真实左右；切回普通帧率会恢复镜像设置");return;}frontMirror=value;saveControls();if(dual!=null)dual.mirror(value);else if(previewRouter!=null)previewRouter.mirrorFront(value);monitorSnapshot();refreshHud();}


    private String lensName(){
        return "1".equals(cameraId)?"前置":physicalId.isEmpty()?"四摄连拍":LensSet.nameOf(physicalId);
    }
    private void lensDialog(){if(recording||busy||activeIndex()==1)return;String note=loficMode==1?" · 关闭LOFIC":"";ArrayList<String> names=new ArrayList<>();ArrayList<String> ids=new ArrayList<>();names.add("多摄 · 后置"+LensSet.zoomSummary()+"倍"+note);ids.add("");for(int role:LensSet.roles()){names.add(LensSet.label(role)+note);ids.add(LensSet.id(role));}if(ids.size()<2){names.clear();ids.clear();names.add("四摄连拍 · 后置0.7—10倍"+note);ids.add("");names.add("超广角 · 0.7倍 / 17mm"+note);ids.add("3");names.add("主摄 · 1倍 / 23mm");ids.add("2");names.add("长焦 · 5倍 / 115mm"+note);ids.add("4");}int selected=ids.indexOf(physicalId);if(selected<0)selected=0;final String[] lensIds=ids.toArray(new String[0]);choose("后摄镜头",names.toArray(new String[0]),selected,i->{if(loficMode==1&&!LensSet.isMain(lensIds[i]))loficMode=0;physicalId=lensIds[i];rearLens=physicalId;zoom=zoomTarget=1;manualFocus=false;focusRegion=null;if(fps>=120&&!lensSupports120(physicalId)){fps=60;Size fallback=sixtySize();if(fallback!=null)videoSize=fallback;dynamic=VideoEncoder.SDR;message(LensSet.nameOf(physicalId)+" 最高支持 60 帧，已切回 60 fps · 4:3");}saveControls();openCamera();});}
    private float[] zoomLimits(){
    if(activeIndex()==0&&physicalId.isEmpty())return new float[]{0.6f,17.2f};
    return new float[]{1f,4f};
  }
  private Range<Float> zoomRange(){float[] l=zoomLimits();return new Range<>(l[0],l[1]);}
  private float zoomMax(){return zoomLimits()[1];}
  private boolean zoomAllowed(){return zoomMax()>1.0001f;}
 private float wheelZoomStep(float value){Range<Float> range=zoomRange();float low=(float)Math.ceil(range.getLower()*10f-.0001f)/10f,high=(float)Math.floor(range.getUpper()*10f+.0001f)/10f;return low<=high?Math.max(low,Math.min(high,Math.round(value*10f)/10f)):range.clamp(value);}
    private void moveWheelZoom(float value){
        float target=wheelZoomStep(value);if(wheelZoomRunning){zoomTarget=target;return;}if(Math.abs(target-zoom)<.0001f){zoomTarget=target;return;}
        cancelVolumeZoomAnimation();zoomTarget=target;wheelZoomRunning=true;
        volumeZoomAnimation=new Runnable(){long last=SystemClock.uptimeMillis()-16;public void run(){
            if(!resumed||!zoomAllowed()){cancelVolumeZoomAnimation();zoomTarget=zoom;return;}
            long now=SystemClock.uptimeMillis();long elapsed=Math.max(1,Math.min(64,now-last));last=now;float next=zoom+(zoomTarget-zoom)*(1f-(float)Math.exp(-elapsed/35.0));
            if(Math.abs(zoomTarget-next)<.001f)next=zoomTarget;zoom=next;zoomRequestedValue=zoom;zoomAppliedAfterMs=-1;zoomRequestedAt=now;updateControls();
            if(zoom==zoomTarget){wheelZoomRunning=false;volumeZoomAnimation=null;}else main.postDelayed(this,16);
        }};main.post(volumeZoomAnimation);
    }
    private void setZoomTarget(float target){if(!zoomAllowed())return;cancelVolumeZoomAnimation();zoomRequestedValue=zoom=zoomTarget=zoomRange().clamp(target);zoomAppliedAfterMs=-1;zoomRequestedAt=SystemClock.uptimeMillis();updateControls();}
    void setRearMirror(boolean mirrored){
        rearMirror=mirrored;saveControls();
        if(dual!=null)dual.mirrorRear(mirrored);else if(previewRouter!=null)previewRouter.mirrorRear(mirrored);
        Diagnostics.event(this,"REAR mirror="+mirrored);refreshHud();
    }
    private void rearPreviewDialog(){
        GlassDialog dialog=new GlassDialog(this,"背屏预览");
        for(boolean mirrored:new boolean[]{true,false})dialog.row(mirrored?"镜像 · 自拍观看":"真实左右",rearMirror==mirrored,()->{
            setRearMirror(mirrored);
        });
        dialog.navigationRow("方向校正",false,()->rearOrientationDialog());
        dialog.navigationRow("镜头红圈位置微调",false,()->rearLensCalibration());
        dialog.show();
    }
    private void rearLensCalibration(){
        if(!rearMonitorActive()||rear==null||rearActiveLens().isEmpty()){message("请先打开背屏并选择一个后置镜头");return;}
        GlassDialog d=new GlassDialog(this,"镜头红圈位置微调");LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);TextView hint=d.text("观察背屏镜头边缘，每次微调约 0.2 毫米，调整自动保存。",12);hint.setTextColor(0xFFBBC0C2);box.addView(hint);
        LinearLayout move=new LinearLayout(this);move.setGravity(Gravity.CENTER);String[] names={"左","右","上","下"};int[][] shifts={{-3,0},{3,0},{0,-3},{0,3}};for(int i=0;i<names.length;i++){final int n=i;TextView button=calibrationButton(names[i]);button.setOnClickListener(v->{if(rear!=null)rear.adjustLensIndicator(shifts[n][0],shifts[n][1],0,false);});LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(42),1);lp.setMargins(dp(2),dp(4),dp(2),0);move.addView(button,lp);}box.addView(move);
        LinearLayout size=new LinearLayout(this);size.setGravity(Gravity.CENTER);String[] titles={"缩小","放大","恢复"};for(int i=0;i<titles.length;i++){final int n=i;TextView button=calibrationButton(titles[i]);button.setOnClickListener(v->{if(rear!=null)rear.adjustLensIndicator(0,0,n==0?-3:n==1?3:0,n==2);});LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(42),1);lp.setMargins(dp(2),dp(4),dp(2),0);size.addView(button,lp);}box.addView(size);d.content(box);d.show();
    }
    private TextView calibrationButton(String label){TextView b=new TextView(this);b.setText(label);b.setTextColor(Color.WHITE);b.setTextSize(13);b.setGravity(Gravity.CENTER);android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(0xFF303433);bg.setCornerRadius(dp(10));b.setBackground(bg);return b;}
    private void mainScreenDialog(){
        GlassDialog dialog=new GlassDialog(this,"背屏录制 · 主屏显示");
        dialog.row("保持主屏开启",!screenPolicy.enabled(),"screen_unlock_portrait",()->setAutoMainBlack(false));
        dialog.row("开始录制5秒后，主屏全黑",screenPolicy.enabled(),"screen_lock_portrait",()->setAutoMainBlack(true));
        
        dialog.show();
    }
    void setAutoMainBlack(boolean value){screenPolicy.enabled(value);saveControls();refreshScreenPolicy();monitorSnapshot();}


    void wakeMainForTake(){if(mainBlack){screenPolicy.userWake();refreshScreenPolicy();}}
    private JSONArray screenEventsSnapshot(){synchronized(mainScreenEvents){return new JSONArray(mainScreenEvents);}}
    private void refreshScreenPolicy(){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->refreshScreenPolicy());return;}
        main.removeCallbacks(screenCheck);
        long delay=screenPolicy.delay(SystemClock.elapsedRealtime(),recording,rearMonitorActive());
        setMainBlack(delay==0);
        if(delay>0)main.postDelayed(screenCheck,delay);
        if(rear!=null)rear.recordingState(recording,recordingElapsedMs());
    }
    private void setMainBlack(boolean value){
        if(mainBlack==value||blackCover==null)return;
        mainBlack=value;
        refreshPrompter();
        if(value){
            GlassDialog.dismissAll(this);
            WindowInsetsController bars=getWindow().getInsetsController();
            if(bars!=null){bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);bars.hide(WindowInsets.Type.systemBars());}
        }
        WindowManager.LayoutParams attrs=getWindow().getAttributes();
        if(value){savedScreenBrightness=attrs.screenBrightness;savedButtonBrightness=attrs.buttonBrightness;attrs.screenBrightness=0f;attrs.buttonBrightness=0f;}
        else{attrs.screenBrightness=savedScreenBrightness;attrs.buttonBrightness=savedButtonBrightness;}
        getWindow().setAttributes(attrs);
        viewfinder.setAlpha(value?0f:1f);hud.setVisibility(value?View.INVISIBLE:View.VISIBLE);blackCover.setVisibility(value?View.VISIBLE:View.GONE);
        if(dual!=null)dual.primaryVisible(!value);else if(previewRouter!=null)previewRouter.primaryVisible(!value);
        try{JSONObject event=new JSONObject();event.put("black",value);event.put("elapsedMs",SystemClock.elapsedRealtime()-started);event.put("brightness",attrs.screenBrightness);synchronized(mainScreenEvents){mainScreenEvents.add(event);}}catch(JSONException ignored){}
        Diagnostics.event(this,"MAIN_BLACK "+value+" recordingMs="+(SystemClock.elapsedRealtime()-started));monitorSnapshot();refreshHud();
    }
    private void rearOrientationDialog(){
        choose("背屏画面方向",new String[]{
            "跟随主屏方向","旋转 0°","旋转 90°","旋转 180°","旋转 270°"
        }
        ,rearRotationOverride<0?0:rearRotationOverride/90+1,i->{
            rearRotationOverride=i==0?-1:(i-1)*90;saveControls();if(rear!=null){
                rear.fit();if(dual!=null)dual.rearRotation(rearPreviewRotation(rear.getDisplay()));else if(previewRouter!=null)previewRouter.orientation(imageRotation(),rearPreviewRotation(rear.getDisplay()));
            }
        }
        );
    }
    private String evLabel(){Rational step=chars==null?null:chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);return String.format(Locale.US,"%+.1f EV",exposureCompensation*(step==null?0:step.doubleValue()));}
    private void evDialog(){
        if(manualExposure&&fps<120){
            GlassDialog dialog=new GlassDialog(this,"曝光补偿");TextView hint=dialog.text("手动 ISO／快门时无法调节 EV。切回自动曝光后即可使用。",14);hint.setPadding(dp(8),dp(8),dp(8),dp(12));dialog.content(hint);
            dialog.row("切换到自动曝光并调整 EV",false,()->{manualExposure=false;updateControls();evDialog();});dialog.show();return;
        }
        if(chars==null){Toast.makeText(this,"相机尚未准备好",Toast.LENGTH_SHORT).show();return;}
        Range<Integer> range=chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        Rational step=chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        if(range==null||step==null||step.doubleValue()<=0||range.getLower().equals(range.getUpper())){Toast.makeText(this,"此镜头没有开放曝光补偿",Toast.LENGTH_SHORT).show();return;}double increment=step.doubleValue();
        PrecisionSheet.show(this,"曝光补偿",range.getLower()*increment,range.getUpper()*increment,exposureCompensation*increment,increment,false,"EV",value->String.format(Locale.US,"%+.2f EV",Math.rint(value/increment)*increment),value->{exposureCompensation=range.clamp((int)Math.round(value/increment));updateControls();},()->{exposureCompensation=0;updateControls();},exposureCompensation==0,()->"实际："+String.format(Locale.US,"%+.2f EV",lastResult.optInt("exposureCompensation",exposureCompensation)*increment));
    }


    private final class CameraHud extends View {
        final GlassIcons icons=new GlassIcons(MainActivity.this);final Paint paint=new Paint(3);final ArrayList<RectF> hits=new ArrayList<>();final ArrayList<Runnable> actions=new ArrayList<>();final ArrayList<String> labels=new ArrayList<>();
        final RectF zoomBar = new RectF(), zoomHit = new RectF();
        float focusX, focusY, touchX, touchY, downX, downY, zoomStartValue, zoomNativeTarget;
        volatile long focusTime;
        long pressTime;
        boolean zoomGesture, draggingZoom, zoomMoved, zoomFine, focusTapEligible;
        int pressed = -1;

        private volatile float rearOpacity, zoomOpacity, histogramOpacity;
        private final ControlFade rearFade = new ControlFade(activeIndex() == 0 ? 1 : 0);
        private final ControlFade zoomFade = new ControlFade(fourCameraMode() ? 1 : 0);
        private final ControlFade histogramFade = new ControlFade(0);
        private final ControlFade.Label formatLabel = new ControlFade.Label();
        private final ControlFade.Label sizeLabel = new ControlFade.Label();
        private final ControlFade.Label frameRateLabel = new ControlFade.Label();
        private final ControlFade.Label focusLabel = new ControlFade.Label();
        private String displayedRearLens = "";
        private boolean displayedRearOn;
        private ExposureAssist.Histogram displayedHistogram;
        private volatile int displayedHistogramSource = -1;
        private float displayedZoom;
        private Range<Float> displayedZoomRange;
        private long frameTime;
        private boolean animateControls;
        private final LinearGradient zoomShade = new LinearGradient(0, 0, 0, 1,
                Color.TRANSPARENT, 0xA8000000, Shader.TileMode.CLAMP);
        private final Matrix zoomShadeMatrix = new Matrix();
        CameraHud(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);setContentDescription("Open Gate");}
        void text(Canvas c,String value,float x,float y,float size,int color,Paint.Align align){paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setTypeface(Typeface.create("sans-serif-medium",0));paint.setTextSize(dp(size));paint.setTextAlign(align);paint.setColor(color);c.drawText(value,x,y,paint);}
        void hit(RectF b,String label,Runnable action){hits.add(new RectF(b));labels.add(label);actions.add(action);}
        void fitText(Canvas c,String value,float y,float limit,float size){paint.setTypeface(Typeface.create("sans-serif-medium",0));paint.setTextSize(dp(size));while(paint.measureText(value)>limit&&size>7){size-=.5f;paint.setTextSize(dp(size));}text(c,value,0,y,size,Color.WHITE,Paint.Align.CENTER);}
        private void paintCell(Canvas canvas, RectF bounds, String value, String icon, boolean down) {
            if (down) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x18FFFFFF);
                canvas.drawRoundRect(bounds, dp(10), dp(10), paint);
            }
            int save = canvas.save();
            canvas.translate(bounds.centerX(), bounds.centerY());
            canvas.rotate(uiAngle());
            if (icon != null) icons.draw(canvas, icon, 0, 0, dp(23), 255);
            else fitText(canvas, value, dp(4), Math.min(bounds.width(), bounds.height()) - dp(7), 12);
            canvas.restoreToCount(save);
        }

        private void cell(Canvas canvas, RectF bounds, String value, String icon,
                          String label, Runnable action) {
            paintCell(canvas, bounds, value, icon, pressed == hits.size() && action != null);
            hit(bounds, label, action);
        }

        private int opacityLayer(Canvas canvas, RectF bounds, float opacity) {
            return opacity >= 1 ? canvas.save()
                    : canvas.saveLayerAlpha(bounds, Math.round(255 * opacity));
        }

        private void fadingLabel(Canvas canvas, RectF bounds, String value, String label,
                                 Runnable action, ControlFade.Label motion) {
            float alpha = motion.update(value, frameTime, animateControls);
            if (alpha < 1f && motion.previous != null) {
                int layer = opacityLayer(canvas, bounds, 1f - alpha);
                paintCell(canvas, bounds, motion.previous, null, false);
                canvas.restoreToCount(layer);
            }
            if (alpha > 0f) {
                int layer = opacityLayer(canvas, bounds, alpha);
                paintCell(canvas, bounds, value, null, pressed == hits.size() && action != null);
                canvas.restoreToCount(layer);
            }
            hit(bounds, label, action);
        }

        private void omitHit() {
            // Keep virtual control IDs stable while the rear controls and histogram fade out.
            hit(new RectF(), "", null);
        }

        private RectF dockButtonBounds(float x, float y) {
            return new RectF(x - dp(32), y - dp(32), x + dp(32), y + dp(32));
        }

        private void paintDockIcon(Canvas canvas, String icon, float x, float y, boolean selected) {
            LiquidGlass.iconWell(canvas, paint, x, y, dp(26), selected);
            int save = canvas.save();
            canvas.rotate(uiAngle(), x, y);
            boolean back = "phone_back".equals(icon);
            icons.draw(canvas, icon, x, y, dp(29), back && !selected ? 88 : 255,
                    back && selected ? 0xFFEEDBAD : Color.WHITE);
            canvas.restoreToCount(save);
        }

        private void drawRearButton(Canvas canvas, CameraLayout layout, boolean rear) {
            RectF bounds = dockButtonBounds(layout.rearX, layout.cy);
            if (rearOpacity > 0) {
                int layer = opacityLayer(canvas, bounds, rearOpacity);
                boolean album=!hasRearDisplay();
 paintDockIcon(canvas, album?"videocam":"phone_back", layout.rearX, layout.cy,
                        !album && (displayedRearOn || (rear && pressed == hits.size())));
                canvas.restoreToCount(layer);
            }
            if (rear && rearOpacity > 0)
                if (!hasRearDisplay()) hit(bounds, "相册", MainActivity.this::openGallery);
 else hit(bounds, "背屏 " + (displayedRearOn ? "开启" : "关闭"), MainActivity.this::toggleRear);
            else if (activeIndex() == 1) {
                // 前置，同一位置放相册入口，样式与后置一致
                paintDockIcon(canvas, "photo_library", layout.rearX, layout.cy, pressed == hits.size());
                hit(bounds, "相册", MainActivity.this::openGallery);
            }
            else omitHit();
        }

        void localInfo(Canvas canvas, RectF bounds, float widthDp, float heightDp, Runnable draw) {
            int save = canvas.save();
            canvas.clipRect(bounds);
            canvas.translate(bounds.centerX(), bounds.centerY());
            float angle = uiAngle();
            double radians = Math.toRadians(angle);
            float sine = (float) Math.abs(Math.sin(radians));
            float cosine = (float) Math.abs(Math.cos(radians));
            float width = dp(widthDp), height = dp(heightDp);
            float fit = Math.min(1f, Math.min((bounds.width() - dp(4)) / (width * cosine + height * sine),
                    (bounds.height() - dp(4)) / (width * sine + height * cosine)));
            canvas.scale(fit, fit);
            canvas.rotate(angle);
            draw.run();
            canvas.restoreToCount(save);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            hits.clear();
            actions.clear();
            labels.clear();
            frameTime = SystemClock.uptimeMillis();
            animateControls = android.animation.ValueAnimator.areAnimatorsEnabled();
            boolean rear = activeIndex() == 0;
            rearFade.toward(rear ? 1 : 0, frameTime, animateControls);
            rearOpacity = rearFade.value(frameTime);
            if (rear) {
                displayedRearLens = shortRearLens();
                displayedRearOn = wantRear;
            }
            CameraLayout layout = cameraLayout();
            RectF frame = layout.preview;
            if(grid){int save=c.save();c.clipRect(frame);paint.setShader(null);paint.setColor(0x32FFFFFF);paint.setStrokeWidth(dp(.5f));for(int i=1;i<3;i++){c.drawLine(frame.left+frame.width()*i/3,frame.top,frame.left+frame.width()*i/3,frame.bottom,paint);c.drawLine(frame.left,frame.top+frame.height()*i/3,frame.right,frame.top+frame.height()*i/3,paint);}c.restoreToCount(save);}
            drawPreviewZoom(c, layout);
            int clean=c.save();c.clipOutRect(frame);
            drawFormatRow(c, layout, rear);
            int measuredIso=lastResult.optInt("iso",0),measuredK=lastResult.optBoolean("wbInterpolated")?kelvin:lastResult.optInt("wbKelvin",0);String focus=lastResult.optDouble("focusDiopters",0)<.015?"∞":String.format(Locale.US,"%.1fD",lastResult.optDouble("focusDiopters",0));
            String[] values={measuredIso>0?String.valueOf(measuredIso):"—",lastResult.optLong("exposureNs",0)>0?"1/"+PrecisionSheet.number(1000000000.0/lastResult.optLong("exposureNs",1)):"—",measuredK>0?(lastResult.optBoolean("wbInterpolated")?"≈":"")+measuredK+"K":"—",focus,evLabel().replace(" EV",""),""};
            String[] tags={"ISO","S","WB",manualFocus?"MF":"AF","EV",""};String[] descriptions={"感光度","快门","白平衡","对焦","曝光补偿","测光"};Runnable[] controls={()->isoDialog(),()->shutterDialog(),()->wbDialog(),()->focusDialog(),()->evDialog(),()->meteringDialog()};
            for (int i = 0; i < 6; i++) {
                RectF bounds = layout.parameter(i);
                String label = descriptions[i] + (i == 5 ? " " + MeteringControl.label(meteringMode)
                        : " " + values[i]);
                if (i == 3) fadingLabel(c, bounds, tags[i], label, controls[i], focusLabel);
                else cell(c, bounds, i == 5 ? "测光" : tags[i], null, label, controls[i]);
            }
            drawHistogram(c, layout.info(0));
            if(recording){localInfo(c,layout.info(1),92,34,()->RecordingBadge.draw(MainActivity.this,c,paint,0,0,SystemClock.elapsedRealtime()-started));if(encoder!=null)localInfo(c,layout.info(2),72,67,()->{text(c,String.format(Locale.US,"%.1f fps",encoder.liveFps()),0,-dp(10),11,Color.WHITE,Paint.Align.CENTER);text(c,String.format(Locale.US,"%.0f Mbps",encoder.liveBitrateMbps()),0,dp(7),10,0xFFD1D4D5,Paint.Align.CENTER);float[] level=encoder.levels();for(int ch=0;ch<2;ch++){float y=dp(19+ch*7),signal=(float)Math.max(0,Math.min(1,(20*Math.log10(Math.max(.001,level[ch]))+60)/60));paint.setColor(0x44FFFFFF);c.drawRoundRect(-dp(20),y,dp(20),y+dp(3),dp(1.5f),dp(1.5f),paint);paint.setColor(level[ch]>.98?0xFFFF7378:0xFFD7DFDA);c.drawRoundRect(-dp(20),y,-dp(20)+dp(40)*signal,y+dp(3),dp(1.5f),dp(1.5f),paint);}});}
            else if(!failure.isEmpty())localInfo(c,layout.info(1),62,19,()->text(c,"相机未就绪",0,dp(4),10,0xFFFFB1B3,Paint.Align.CENTER));
            drawRearButton(c, layout, rear);
            paintDockIcon(c, "cameraswitch", layout.flipX, layout.cy, pressed == hits.size());
            hit(dockButtonBounds(layout.flipX, layout.cy), "前／后", MainActivity.this::flipCamera);
            RecordControl.draw(c, paint, layout.cx, layout.cy, getResources().getDisplayMetrics().density,
                    recording, busy);
            hit(new RectF(layout.cx - dp(36), layout.cy - dp(36), layout.cx + dp(36), layout.cy + dp(36)),
                    recording ? "停止录像" : "开始录像", MainActivity.this::toggleRecord);
            c.restoreToCount(clean);
            if (uiMotion.running(frameTime) || pressed >= 0 || draggingZoom || busy
                    || rearFade.running(frameTime) || zoomFade.running(frameTime)
                    || histogramFade.running(frameTime) || formatLabel.running(frameTime)
                    || sizeLabel.running(frameTime) || frameRateLabel.running(frameTime)
                    || focusLabel.running(frameTime)) postInvalidateOnAnimation();
        }

        private void drawHistogram(Canvas canvas, RectF bounds) {
            int source = activeIndex();
            ExposureAssist.Histogram next = histogramEnabled && histogramSource == source
                    ? exposureHistogram : null;
            // There can be a gap between switching cameras and receiving the next histogram.
            // Keep the last graph visible while the new camera warms up.
            if (next != null) {
                displayedHistogram = next;
                displayedHistogramSource = source;
            }
            boolean visible = histogramEnabled && displayedHistogram != null;
            histogramFade.toward(visible ? 1 : 0, frameTime, animateControls);
            histogramOpacity = histogramFade.value(frameTime);
            if (!histogramEnabled && histogramOpacity <= 0) {
                displayedHistogram = null;
                displayedHistogramSource = -1;
            }
            if (displayedHistogram != null && histogramOpacity > 0) {
                ExposureAssist.Histogram histogram = displayedHistogram;
                int layer = opacityLayer(canvas, bounds, histogramOpacity);
                localInfo(canvas, bounds, 66, 39, () -> paintHistogram(canvas, histogram));
                canvas.restoreToCount(layer);
            }
            if (visible && histogramOpacity > 0)
                hit(bounds, "亮度直方图", MainActivity.this::exposureAssistDialog);
            else omitHit();
        }

        private void paintHistogram(Canvas canvas, ExposureAssist.Histogram histogram) {
            int peak = 1;
            for (int count : histogram.bins) peak = Math.max(peak, count);
            float width = dp(66), height = dp(37), step = width / histogram.bins.length;
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xDDE4E5E6);
            for (int i = 0; i < histogram.bins.length; i++) {
                float x = -width / 2 + i * step;
                canvas.drawRect(x, height / 2 - height * histogram.bins[i] / peak,
                        x + Math.max(1, step), height / 2, paint);
            }
            paint.setColor(0x55FFFFFF);
            canvas.drawRect(-width / 2, height / 2, width / 2, height / 2 + dp(.5f), paint);
        }

        private String shortRearLens() {
            if (physicalId.isEmpty()) return "四摄";
  if (LensSet.role(physicalId) == LensSet.ULTRA) return "超广角";
            if (LensSet.role(physicalId) == LensSet.TELE) return "长焦";
            if (LensSet.isMain(physicalId)) return "主摄";
            return LensSet.role(physicalId) == LensSet.PERI ? "潜望" : "四摄";
        }

        private void drawFormatRow(Canvas canvas, CameraLayout layout, boolean rear) {
            float progress = prompterProgress;
            float presence = progress < .5f ? Math.max(0, 1f - progress / .34f)
                    : Math.min(1f, (progress - .5f) / .46f);
            if (presence <= 0) return;
            int layer = opacityLayer(canvas, layout.top, presence);
            canvas.scale(1f, .72f + .28f * presence, layout.top.centerX(), layout.top.centerY());
            fadingLabel(canvas, layout.top(0), dynamic == VideoEncoder.SDR ? "SDR" : "DV",
                    "格式 " + dynamicName(), rear ? MainActivity.this::rangeDialog : null, formatLabel);
            fadingLabel(canvas, layout.top(1), qualityLabel(), "分辨率 " + qualityLabel(),
                    MainActivity.this::sizeDialog, sizeLabel);
            fadingLabel(canvas, layout.top(2), String.valueOf(fps), "帧率 " + fps,
                    MainActivity.this::fpsDialog, frameRateLabel);
            RectF lens = layout.top(3);
            if (rearOpacity > 0) {
                int lensLayer = opacityLayer(canvas, lens, rearOpacity);
                paintCell(canvas, lens, displayedRearLens, null, rear && pressed == hits.size());
                canvas.restoreToCount(lensLayer);
            }
            if (rear && rearOpacity > 0) hit(lens, "镜头 " + lensName(), MainActivity.this::lensDialog);
            else omitHit();
            cell(canvas, layout.top(4), "", "settings", "设置", MainActivity.this::moreDialog);
            canvas.restoreToCount(layer);
        }

        private void drawPreviewZoom(Canvas canvas, CameraLayout layout) {
            zoomBar.setEmpty();
            zoomHit.setEmpty();
            boolean visible = zoomAllowed() && !layout.zoom.isEmpty();
            zoomFade.toward(visible ? 1 : 0, frameTime, animateControls);
            zoomOpacity = zoomFade.value(frameTime);
            if (visible) {
                displayedZoom = zoom;
                displayedZoomRange = zoomRange();
            }
            if (!visible && zoomOpacity <= 0) return;

            RectF frame = layout.preview;
            float shadeTop = Math.max(frame.top, layout.zoom.top - dp(10));
            zoomBar.set(layout.zoom);
            zoomHit.set(frame.left, shadeTop, frame.right, frame.bottom);
            if (zoomOpacity <= 0 || displayedZoomRange == null) return;

            int overlay = zoomOpacity < 1
                    ? canvas.saveLayerAlpha(frame.left, shadeTop, frame.right, frame.bottom,
                            Math.round(255 * zoomOpacity))
                    : canvas.save();
            canvas.clipRect(frame);
            zoomShadeMatrix.setScale(1, frame.bottom - shadeTop);
            zoomShadeMatrix.postTranslate(0, shadeTop);
            zoomShade.setLocalMatrix(zoomShadeMatrix);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setShader(zoomShade);
            canvas.drawRect(frame.left, shadeTop, frame.right, frame.bottom, paint);
            paint.setShader(null);
            drawZoomWheel(canvas, layout.zoom, displayedZoomRange, displayedZoom);
            canvas.restoreToCount(overlay);
        }

        void resetPressForLayout() {
            pressed = -1;
            zoomGesture = false;
            draggingZoom = false;
            focusTapEligible = false;
            zoomNativeTarget = 0;
            capsuleZoom = 0f;
        }

        private ZoomWheel zoomWheel;

        private ZoomWheel wheel() {
          if (zoomWheel == null) zoomWheel = new ZoomWheel(getResources().getDisplayMetrics().density);
          return zoomWheel;
        }

        private void drawZoomWheel(Canvas canvas, RectF bounds, Range<Float> range, float visibleZoom) {
          wheel().draw(canvas, bounds, range, visibleZoom, uiAngle(), LensSet.nativeRatios(), gearShown, activeIndex()!=1&&physicalId.isEmpty());
        }

        private float nativeZoomLabelAt(float x, float y) {
          return wheel().hitTestLabel(x, y);
        }

      @Override public boolean onTouchEvent(MotionEvent event) {
            if (prompterLayoutAnimator != null) return true;
            int action = event.getActionMasked();
            touchX = event.getX();
            touchY = event.getY();
            if (action == MotionEvent.ACTION_DOWN) {
                beginTouch();
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                // A second finger cancels the current single-finger operation.
                pressed = -1;
                draggingZoom = false;
                focusTapEligible = false;
            } else if (zoomGesture) {
                handleZoomTouch(action);
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (touchDistance() > ViewConfiguration.get(getContext()).getScaledTouchSlop()
                        || zoomHit.contains(touchX, touchY)) focusTapEligible = false;
            } else if (action == MotionEvent.ACTION_UP) {
                if (pressed >= 0 && pressed < hits.size() && hits.get(pressed).contains(touchX, touchY)
                        && !busy && actions.get(pressed) != null) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    RectF target = hits.get(pressed);
                    menuAnchorX = target.centerX();
                    menuAnchorY = target.centerY();
                    Runnable actionToRun = actions.get(pressed);
                    resetPressForLayout();
                    actionToRun.run();
                } else if (focusTapEligible && !zoomHit.contains(touchX, touchY)
                        && touchDistance() <= ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    tapFocus(touchX, touchY);
                }
                resetPressForLayout();
                invalidate();
            } else if (action == MotionEvent.ACTION_CANCEL) {
                resetPressForLayout();
                invalidate();
            }
            return true;
        }

        private void beginTouch() {
            resetPressForLayout();
            for (int i = hits.size() - 1; i >= 0; i--) {
                if (hits.get(i).contains(touchX, touchY) && actions.get(i) != null) {
                    pressed = i;
                    break;
                }
            }
            downX = touchX;
            downY = touchY;
            // Keep ownership until UP even if the pointer leaves the wheel or the wheel fades away.
            zoomGesture = pressed < 0 && zoomHit.contains(downX, downY);
            if (zoomGesture) {main.removeCallbacks(hideGear);capsuleZoom = gearShown ? 0f : wheel().capsuleValueAt(downX, downY);}
            focusTapEligible = pressed < 0 && !zoomGesture;
            if (zoomGesture && zoomAllowed() && !busy) {
                draggingZoom = true;
                zoomMoved = false;
                zoomFine = false;
                pressTime = SystemClock.uptimeMillis();
                zoomNativeTarget = gearShown ? nativeZoomLabelAt(downX, downY) : 0f;
                stopVolumeZoom();
                cancelVolumeZoomAnimation();
                zoomTarget = zoomStartValue = zoom;
            }
            invalidate();
        }

        private double touchDistance() {
            return Math.hypot(touchX - downX, touchY - downY);
        }

        private float draggedZoomValue() {
          return wheel().zoomForDrag(zoomRange(), zoomStartValue, touchX - downX, zoomFine);
        }

        private final Runnable hideGear = () -> {gearShown = false;invalidate();};

        private void handleZoomTouch(int action) {
            if (!zoomAllowed() || busy) draggingZoom = false;
            if (draggingZoom && action == MotionEvent.ACTION_MOVE) {
                if (!gearShown && touchDistance() > dp(2)) {gearShown = true;capsuleZoom = 0f;invalidate();}
                if (!zoomMoved && !zoomFine && SystemClock.uptimeMillis() - pressTime > 450) {
                    zoomFine = true;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                if (touchDistance() > dp(3)) zoomMoved = true;
                if (zoomMoved) moveWheelZoom(draggedZoomValue());
            } else if (draggingZoom && action == MotionEvent.ACTION_UP) {
                if (zoomMoved || touchDistance() > dp(3)) {
                    moveWheelZoom(draggedZoomValue());
                } else if (capsuleZoom > 0f) {
                    smoothZoomTo(capsuleZoom, 280, true);
                } else if (zoomBar.contains(downX, downY) && zoomBar.contains(touchX, touchY)) {
                    Range<Float> range = zoomRange();
                    float target = zoomNativeTarget > 0 ? zoomNativeTarget
                            : wheelZoomStep(wheel().zoomForTap(range, zoom, touchX - zoomBar.centerX()));
                    long duration = Math.max(260, Math.min(750,
                            260 + Math.round(250 * Math.abs(Math.log(target / zoom)))));
                    smoothZoomTo(target, duration, true);
                }
            } else if (draggingZoom && action == MotionEvent.ACTION_CANCEL) {
                moveWheelZoom(zoom);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                resetPressForLayout();
                if (gearShown) main.postDelayed(hideGear, 1200);
                invalidate();
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            resetPressForLayout();
            post(() -> sendAccessibilityEvent(
                    android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED));
        }

        @Override public android.view.accessibility.AccessibilityNodeProvider getAccessibilityNodeProvider(){return new android.view.accessibility.AccessibilityNodeProvider(){public android.view.accessibility.AccessibilityNodeInfo createAccessibilityNodeInfo(int id){android.view.accessibility.AccessibilityNodeInfo n=android.view.accessibility.AccessibilityNodeInfo.obtain();n.setPackageName(getPackageName());if(id==View.NO_ID){n.setSource(CameraHud.this);n.setClassName("android.view.ViewGroup");n.setBoundsInParent(new Rect(0,0,getWidth(),getHeight()));int[] xy=new int[2];getLocationOnScreen(xy);n.setBoundsInScreen(new Rect(xy[0],xy[1],xy[0]+getWidth(),xy[1]+getHeight()));if(getParent() instanceof View)n.setParent((View)getParent());n.setEnabled(true);n.setVisibleToUser(isShown());for(int i=0;i<hits.size();i++)if(!hits.get(i).isEmpty())n.addChild(CameraHud.this,i);return n;}if(id<0||id>=hits.size()||hits.get(id).isEmpty())return null;n.setSource(CameraHud.this,id);n.setParent(CameraHud.this);n.setClassName(actions.get(id)==null?"android.widget.TextView":"android.widget.Button");n.setText(labels.get(id));n.setContentDescription(labels.get(id));n.setClickable(actions.get(id)!=null);n.setEnabled(!busy);n.setVisibleToUser(isShown());Rect b=new Rect();hits.get(id).roundOut(b);n.setBoundsInParent(b);int[] xy=new int[2];getLocationOnScreen(xy);b.offset(xy[0],xy[1]);n.setBoundsInScreen(b);if(actions.get(id)!=null)n.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);return n;}public boolean performAction(int id,int action,Bundle args){if(action==android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK&&id>=0&&id<actions.size()&&actions.get(id)!=null&&!busy&&prompterLayoutAnimator==null){menuAnchorX=hits.get(id).centerX();menuAnchorY=hits.get(id).centerY();actions.get(id).run();return true;}return super.performAction(id,action,args);}};}
    }
}
