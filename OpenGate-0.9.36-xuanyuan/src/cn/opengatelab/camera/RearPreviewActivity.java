package cn.opengatelab.camera;

import android.app.Activity;
import android.graphics.RectF;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.util.Size;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.TextView;

/** The monitor and its controls use separate areas on the rear display. */
public class RearPreviewActivity extends Activity {
    private FrameLayout root,controlArea,timerArea;private PrompterPanel prompterPanel;private int prompterQuarter;private SurfaceView preview;private LensIndicator lensIndicator;private FocusOverlay focusOverlay;private RecordButton recordButton;private TextView recordingTimer;
    private boolean resumed,announced;private long surfaceChangedAt;
    private final android.os.Handler lifecycleHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable revealLensAfterEntry=()->{if(resumed&&lensIndicator!=null)lensIndicator.entered();};
    private final Runnable finishIfStillStopped=()->{if(!resumed&&announced&&!isFinishing()&&!isChangingConfigurations())finish();};
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        MainActivity owner=MainActivity.current.get();
        if(owner==null||!owner.rearRequested()||getDisplay().getDisplayId()==Display.DEFAULT_DISPLAY){finish();return;}
        setTurnScreenOn(true);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);WindowManager.LayoutParams attrs=getWindow().getAttributes();attrs.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;getWindow().setAttributes(attrs);getWindow().setColorMode(ActivityInfo.COLOR_MODE_HDR);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
        preview=new SurfaceView(this);preview.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);
        preview.getHolder().addCallback(new SurfaceHolder.Callback(){
            public void surfaceCreated(SurfaceHolder holder){surfaceChangedAt=android.os.SystemClock.uptimeMillis();announceReady();}
            public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){surfaceChangedAt=android.os.SystemClock.uptimeMillis();announceReady();}
            public void surfaceDestroyed(SurfaceHolder holder){MainActivity main=MainActivity.current.get();if(announced&&main!=null)main.rearSurfaceLost(RearPreviewActivity.this);}
        });
        root.addView(preview,new FrameLayout.LayoutParams(-1,-1));lensIndicator=new LensIndicator();root.addView(lensIndicator,new FrameLayout.LayoutParams(-1,-1));focusOverlay=new FocusOverlay();root.addView(focusOverlay,new FrameLayout.LayoutParams(-1,-1));
        prompterPanel = new PrompterPanel(this, owner.prompterSession(), true,
                owner::refreshPrompter, null);
        root.addView(prompterPanel, new FrameLayout.LayoutParams(1, 1));
        prompterPanel.refresh();
        controlArea=new FrameLayout(this);controlArea.setBackgroundColor(Color.BLACK);root.addView(controlArea);
        recordingTimer=new TextView(this);recordingTimer.setTextColor(Color.WHITE);recordingTimer.setTextSize(11);recordingTimer.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));recordingTimer.setGravity(Gravity.CENTER);recordingTimer.setFontFeatureSettings("tnum");recordingTimer.setIncludeFontPadding(false);recordingTimer.setPadding(dp(4),dp(4),dp(4),dp(4));recordingTimer.setBackground(LiquidGlass.recordingBadge(this));recordingTimer.setVisibility(View.GONE);
        timerArea=new FrameLayout(this);controlArea.addView(timerArea,new FrameLayout.LayoutParams(-1,1,Gravity.TOP));FrameLayout.LayoutParams timer=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER);timer.setMargins(dp(3),0,dp(3),0);timerArea.addView(recordingTimer,timer);
        recordButton=new RecordButton();recordButton.setContentDescription("开始录像");recordButton.setOnClickListener(v->{MainActivity main=MainActivity.current.get();if(main!=null)main.rearRecordPressed(this);});controlArea.addView(recordButton,new FrameLayout.LayoutParams(-1,1,Gravity.BOTTOM));
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot)layoutRear();});setContentView(root);root.post(this::layoutRear);
    }
    private void layoutRear(){
        if(root==null||root.getWidth()==0||root.getHeight()==0)return;int w=root.getWidth(),h=root.getHeight();
        // The surface covers the display; the renderer shifts the fitted image.
        // Controls remain centered within the right black margin.
        MainActivity main=MainActivity.current.get();int available=main==null?0:main.rearControlBand(this,w,h,0);int band=Math.max(1,Math.min(dp(72),available));int rightMargin=Math.max(0,(available-band)/2);
        FrameLayout.LayoutParams image=new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT);
        FrameLayout.LayoutParams overlay=new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT);
        FrameLayout.LayoutParams controls=new FrameLayout.LayoutParams(band,h,Gravity.RIGHT|Gravity.TOP);controls.rightMargin=rightMargin;
        preview.setLayoutParams(image);focusOverlay.setLayoutParams(overlay);controlArea.setLayoutParams(controls);
        int half=h/2;FrameLayout.LayoutParams timerSlot=new FrameLayout.LayoutParams(-1,half,Gravity.TOP);timerSlot.topMargin=Math.round(h*149.5f/572f-half/2f);timerArea.setLayoutParams(timerSlot);
        FrameLayout.LayoutParams recordSlot=new FrameLayout.LayoutParams(-1,half,Gravity.TOP);recordSlot.topMargin=Math.round(h*424.5f/572f-half/2f);recordButton.setLayoutParams(recordSlot);
        placePrompter();
    }

    private void placePrompter() {
        if (prompterPanel == null || root.getWidth() == 0 || root.getHeight() == 0) return;
        float width = root.getWidth(), height = root.getHeight();
        prompterPanel.place(new RectF(width * .355f, height * .12f,
                width * .81f, height * .88f), prompterQuarter);
    }

    void refreshPrompter() {
        if (prompterPanel != null) prompterPanel.refresh();
    }
    void lensChanged(String id){if(lensIndicator!=null)lensIndicator.lens(id);}
    private final class LensIndicator extends View{
        final Paint p=new Paint(3);String current="",target="";boolean entrySettled;
        LensIndicator(){super(RearPreviewActivity.this);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);setAlpha(0);}
        void entered(){if(entrySettled)return;entrySettled=true;current=target;invalidate();if(!current.isEmpty())fadeIn();}
        void suspend(){entrySettled=false;animate().cancel();setAlpha(0);}
        void fadeIn(){animate().alpha(1).setDuration(280).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}
        void lens(String id){
            if(!LensSet.isRear(id))id="";
            if(id.equals(target))return;target=id;
            if(!entrySettled)return;
            animate().cancel();
            if(current.equals(target)){if(!current.isEmpty())fadeIn();return;}
            if(current.isEmpty()||getAlpha()<=0){current=target;invalidate();if(!current.isEmpty())fadeIn();return;}
            animate().alpha(0).setDuration(180).setInterpolator(new android.view.animation.AccelerateInterpolator()).withEndAction(()->{current=target;invalidate();if(entrySettled&&!current.isEmpty())fadeIn();}).start();
        }
        void adjust(int dx,int dy,int dr,boolean reset){if(current.isEmpty())return;android.content.SharedPreferences prefs=getSharedPreferences("rear-lens-geometry",MODE_PRIVATE);android.content.SharedPreferences.Editor e=prefs.edit();for(String axis:new String[]{"x","y","r"}){String key=current+"_"+axis;int delta=axis.equals("x")?dx:axis.equals("y")?dy:dr;int limit=axis.equals("r")?45:100;e.putInt(key,reset?0:Math.max(-limit,Math.min(limit,prefs.getInt(key,0)+delta)));}e.apply();invalidate();}
        @Override protected void onDraw(Canvas c){super.onDraw(c);if(current.isEmpty())return;float sx=getWidth()/904f,sy=getHeight()/572f,scale=Math.min(sx,sy);android.content.SharedPreferences prefs=getSharedPreferences("rear-lens-geometry",MODE_PRIVATE);float ox=prefs.getInt(current+"_x",0),oy=prefs.getInt(current+"_y",0),dr=prefs.getInt(current+"_r",0);p.setColor(Color.WHITE);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(Math.max(2,10*scale));int role=LensSet.role(current);if(role==LensSet.ULTRA){float y=(566+oy)*sy,top=(554+oy)*sy;p.setShader(LiquidGlass.recordingGradient(top,y));android.graphics.Path path=new android.graphics.Path();path.moveTo((55+ox-dr)*sx,top);path.quadTo((65+ox-dr)*sx,y,(100+ox-dr)*sx,y);path.lineTo((260+ox+dr)*sx,y);c.drawPath(path,p);}else{float cx=((role==LensSet.MAIN?148.5f:149.5f)+ox)*sx,cy=((role==LensSet.MAIN?149.5f:424.5f)+oy)*sy;float radius=(131+dr)*scale;p.setShader(LiquidGlass.recordingGradient(cy-radius,cy+radius));c.drawCircle(cx,cy,radius,p);}p.setShader(null);}
    }
    boolean adjustLensIndicator(int dx,int dy,int radius,boolean reset){if(lensIndicator==null||lensIndicator.current.isEmpty())return false;lensIndicator.adjust(dx,dy,radius,reset);return true;}

    private final class FocusOverlay extends View{
        private final Paint p=new Paint(3);private float downX,downY,markX,markY;private long markedAt;
        FocusOverlay(){super(RearPreviewActivity.this);setContentDescription("背屏预览，点击对焦");setFocusable(true);}
        @Override public boolean onTouchEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();return true;}if(e.getActionMasked()==MotionEvent.ACTION_UP){if(Math.hypot(e.getX()-downX,e.getY()-downY)>ViewConfiguration.get(getContext()).getScaledTouchSlop())return true;MainActivity main=MainActivity.current.get();if(main!=null&&main.rearFocusTapped(RearPreviewActivity.this,e.getX(),e.getY(),getWidth(),getHeight())){markX=e.getX();markY=e.getY();markedAt=android.os.SystemClock.uptimeMillis();invalidate();postInvalidateDelayed(900);}performClick();return true;}return true;}
        @Override public boolean performClick(){super.performClick();return true;}
        @Override protected void onDraw(Canvas c){super.onDraw(c);if(android.os.SystemClock.uptimeMillis()-markedAt>850)return;p.setColor(0xFFEEDBAD);p.setStrokeWidth(dp(1.5f));p.setStyle(Paint.Style.STROKE);float radius=dp(14);c.drawRoundRect(markX-radius,markY-radius,markX+radius,markY+radius,dp(3),dp(3),p);}
    }
    private final class RecordButton extends View{
        final Paint p=new Paint(3);boolean recording;
        RecordButton(){super(RearPreviewActivity.this);setFocusable(true);}
        void recording(boolean value){recording=value;setContentDescription(value?"停止录像":"开始录像");invalidate();}
        @Override protected void onDraw(Canvas c){super.onDraw(c);MainActivity main=MainActivity.current.get();boolean busy=main!=null&&main.isBusyForRear();RecordControl.draw(c,p,getWidth()/2f,getHeight()/2f,getResources().getDisplayMetrics().density*.84f,recording,busy);if(busy)postInvalidateDelayed(16);}
    }
    private void announceReady(){if(!resumed||!ready(null))return;MainActivity owner=MainActivity.current.get();if(owner==null||!owner.rearRequested()){finish();return;}if(!announced){announced=true;Diagnostics.event(this,"REAR surface ready "+preview.getHolder().getSurfaceFrame());owner.rearAttached(this);}else owner.rearSurfaceChanged();recordingOrientation(owner.uiQuarter());recordingState(owner.isRecordingForRear(),owner.recordingElapsedMs());lensChanged(owner.rearActiveLens());}
    @Override public void onResume(){super.onResume();resumed=true;lifecycleHandler.removeCallbacks(finishIfStillStopped);announceReady();lifecycleHandler.removeCallbacks(revealLensAfterEntry);lifecycleHandler.postDelayed(revealLensAfterEntry,900);}
    @Override public void onEnterAnimationComplete(){super.onEnterAnimationComplete();lifecycleHandler.removeCallbacks(revealLensAfterEntry);revealLensAfterEntry.run();}
    @Override public void onPause(){resumed=false;lifecycleHandler.removeCallbacks(revealLensAfterEntry);if(lensIndicator!=null)lensIndicator.suspend();MainActivity main=MainActivity.current.get();if(main!=null)main.stopVolumeZoom();super.onPause();}
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);layoutRear();announceReady();}
    @Override public void onStop(){MainActivity main=MainActivity.current.get();if(announced&&main!=null&&!isChangingConfigurations()){if(isFinishing())main.rearClosed(this);else{main.rearSurfaceLost(this);lifecycleHandler.postDelayed(finishIfStillStopped,1500);}}super.onStop();}
    @Override public void onDestroy(){lifecycleHandler.removeCallbacks(finishIfStillStopped);MainActivity main=MainActivity.current.get();if(announced&&main!=null&&!isChangingConfigurations())main.rearClosed(this);super.onDestroy();}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    void recordingOrientation(int primaryQuarter){prompterQuarter=(4-primaryQuarter)&3;placePrompter();if(recordingTimer==null)return;float current=recordingTimer.getRotation(),desired=((4-(primaryQuarter&3))%4)*90f,delta=RotationMotion.shortest(current,desired);if(Math.abs(delta)<.01f)return;recordingTimer.animate().cancel();float target=current+delta;if(recordingTimer.getVisibility()==View.VISIBLE)recordingTimer.animate().rotation(target).setDuration(220).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();else recordingTimer.setRotation(target);}
    void recordingState(boolean recording,long elapsedMs){if(recordingTimer!=null){recordingTimer.setVisibility(recording?View.VISIBLE:View.GONE);String label=RecordingBadge.label(elapsedMs);if(!label.contentEquals(recordingTimer.getText()))recordingTimer.setText(label);recordingTimer.setContentDescription("录制中 "+label);if(recordButton!=null)recordButton.recording(recording);}}
    void setSize(Size ignored){fit();}void fit(){if(root!=null)root.post(this::layoutRear);}
    boolean ready(Size ignored){return preview!=null&&preview.getHolder().getSurface().isValid();}
    boolean bindingReady(){return ready(null)&&android.os.SystemClock.uptimeMillis()-surfaceChangedAt>=60;}
    Surface surface(){return preview.getHolder().getSurface();}Surface recordingSurface(){return surface();}void recordingMonitor(boolean ignored){}
    @Override public boolean onKeyDown(int key,KeyEvent event){MainActivity main=MainActivity.current.get();if(main!=null&&main.handleVolumeDown(key,event))return true;return super.onKeyDown(key,event);}
    @Override public boolean onKeyUp(int key,KeyEvent event){MainActivity main=MainActivity.current.get();if(main!=null&&main.handleVolumeUp(key,event))return true;return super.onKeyUp(key,event);}
}
