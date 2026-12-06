package cn.opengatelab.camera;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** Shared material, spacing, touch targets and motion for every menu level. */
final class GlassDialog extends Dialog {
    private static final java.util.WeakHashMap<GlassDialog,Boolean> open=new java.util.WeakHashMap<>();
    private final Activity owner;private final GlassIcons icons;private final PointF anchor;
    private int entryDirection;
    private static GlassDialog openingParent;private final GlassDialog parent;
    private final android.window.OnBackInvokedCallback backCallback=this::navigateBack;
    private final boolean chipMode,compact,strip;private boolean tall;
 GlassDialog tall(boolean value){tall=value;return this;}private LinearLayout chips;private boolean closing;private final LinearLayout body;private final FrameLayout host,panel;private final ScrollView scroll;private final LinearLayout content;
    GlassDialog(Activity owner,String title){this(owner,title,false);}
    GlassDialog(Activity owner,String title,boolean compact){
        super(owner);this.owner=owner;this.compact=compact;chipMode=title.equals("格式")||title.equals("分辨率")||title.equals("帧率")||title.equals("后摄镜头")||title.equals("测光模式");strip=compact||chipMode;icons=new GlassIcons(owner);parent=openingParent;entryDirection=parent==null?0:1;anchor=parent!=null?new PointF(parent.anchor.x,parent.anchor.y):(owner instanceof MainActivity?((MainActivity)owner).menuAnchor():new PointF());requestWindowFeature(Window.FEATURE_NO_TITLE);body=new LinearLayout(owner);body.setOrientation(1);int pad=dp(strip?6:14);body.setPadding(pad,pad,pad,dp(strip?6:12));body.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout header=new LinearLayout(owner);header.setGravity(Gravity.CENTER_VERTICAL);TextView heading=text(title,16);heading.setTypeface(null,android.graphics.Typeface.BOLD);heading.setPadding(dp(7),0,0,0);header.addView(heading,new LinearLayout.LayoutParams(0,dp(36),1));View exit=icons.view(parent==null?"close":"chevron_right",21);if(parent!=null)exit.setRotation(180);exit.setContentDescription(parent==null?"关闭":"返回");exit.setOnClickListener(v->navigateBack());header.addView(exit,new LinearLayout.LayoutParams(dp(34),dp(34)));if(!strip)body.addView(header);
        scroll=new ScrollView(owner);scroll.setFillViewport(false);scroll.setScrollBarSize(dp(1.2f));scroll.setScrollBarDefaultDelayBeforeFade(600);scroll.setScrollBarFadeDuration(200);content=new LinearLayout(owner);content.setOrientation(1);scroll.addView(content);body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        host=new FrameLayout(owner);host.setClipChildren(false);host.setClipToPadding(false);panel=new FrameLayout(owner);panel.addView(body,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));host.addView(panel);host.setOnTouchListener((v,e)->{if(e.getAction()==MotionEvent.ACTION_UP)navigateBack();return true;});setContentView(host);
        Window window=getWindow();window.setElevation(0);window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_FULLSCREEN);window.setDecorFitsSystemWindows(false);window.setDimAmount(0f);window.setBackgroundBlurRadius(0);
    }
    int dp(float n){return (int)(getContext().getResources().getDisplayMetrics().density*n);}


    TextView text(String value,int sp){TextView t=new TextView(getContext());t.setText(value);t.setTextSize(sp);t.setTextColor(Color.WHITE);return t;}
    void content(View view){content.addView(view);}
    private View circleIcon(String iconName,boolean checked,int metering){
        return new View(owner){final Paint paint=new Paint(3);protected void onDraw(Canvas c){
            LiquidGlass.iconWell(c,paint,getWidth()/2f,getHeight()/2f,Math.min(getWidth(),getHeight())/2f,checked);
            if(metering>=0)MeteringControl.icon(c,getWidth()/2f,getHeight()/2f,dp(22),metering,Color.WHITE);
            else icons.draw(c,iconName,getWidth()/2f,getHeight()/2f,dp(23),255);
        }};
    }
    private void item(String label,boolean checked,int metering,String iconName,Runnable action){item(label,checked,metering,iconName,action,false);}
    private void item(String label,boolean checked,int metering,String iconName,Runnable action,boolean navigation){
        LinearLayout row=new LinearLayout(owner);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(8),dp(7),dp(8),dp(7));row.setMinimumHeight(dp(55));
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();shape.setColor(Color.TRANSPARENT);shape.setCornerRadius(dp(22));
        row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x20FFFFFF),shape,null));
        row.addView(circleIcon(iconName==null?GlassIcons.forLabel(label):iconName,checked,metering),new LinearLayout.LayoutParams(dp(38),dp(38)));
        TextView value=text(label,15);value.setTextColor(checked?Color.WHITE:0xFFE0E1E1);value.setPadding(dp(14),0,dp(8),0);value.setLineSpacing(dp(2),1);row.addView(value,new LinearLayout.LayoutParams(0,-2,1));
        if(checked)row.addView(icons.view("check",20),new LinearLayout.LayoutParams(dp(22),dp(25)));
        row.setContentDescription(label);row.setOnClickListener(v->{if(navigation)runNavigation(action);else runAction(action);});
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=dp(3);content.addView(row,params);
    }
    private void choice(String label,boolean checked,Runnable action){
        if(chips==null){chips=new LinearLayout(owner);chips.setOrientation(LinearLayout.HORIZONTAL);content.addView(chips,new LinearLayout.LayoutParams(-1,dp(64)));}
        String display=label.split(" · ")[0];if(label.startsWith("60 fps")&&label.contains("裁切"))display="60 fps\n裁切";RotatingLabel button=new RotatingLabel(owner);button.setText(display);button.setTextSize(13);button.setGravity(Gravity.CENTER);button.setTextColor(checked?0xFFEEDBAD:0xFFE3E6E2);button.setMaxLines(2);button.setPadding(dp(2),0,dp(2),0);button.setSelectedMarker(checked);button.setContentDescription(label);button.setOnClickListener(v->runAction(action));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(56),1);lp.rightMargin=dp(5);chips.addView(button,lp);
    }
    void navigationRow(String label,boolean checked,Runnable action){navigationRow(label,checked,null,action);}
    void navigationRow(String label,boolean checked,String iconName,Runnable action){item(label,checked,-1,iconName,action,true);}
    void row(String label,boolean checked,Runnable action){if(chipMode)choice(label,checked,action);else item(label,checked,-1,null,action);}
    void row(String label,boolean checked,String iconName,Runnable action){if(chipMode)choice(label,checked,action);else item(label,checked,-1,iconName,action);}
    void iconRow(String label,boolean checked,int mode,Runnable action){if(chipMode)choice(label,checked,action);else item(label,checked,mode,null,action);}
    private void applyViewBlur(){
        android.graphics.drawable.GradientDrawable panel=new android.graphics.drawable.GradientDrawable();panel.setColor(0xFF1D2021);panel.setCornerRadius(dp(24));this.panel.setBackground(panel);this.panel.setClipToOutline(true);
    }
    private static final class RotatingLabel extends TextView{float angle;boolean selectedMarker;final Paint marker=new Paint(3);RotatingLabel(Context c){super(c);}void orientation(float v){angle=v;invalidate();}void setSelectedMarker(boolean v){selectedMarker=v;invalidate();}@Override protected void onDraw(Canvas c){int n=c.save();c.rotate(angle,getWidth()/2f,getHeight()/2f);super.onDraw(c);if(selectedMarker){marker.setColor(0xFFEEDBAD);float d=getResources().getDisplayMetrics().density;float y=getHeight()/2f+17*d;c.drawRoundRect(getWidth()/2f-7*d,y,getWidth()/2f+7*d,y+2*d,d,d,marker);}c.restoreToCount(n);}}
    private void rotateStrip(View v,float angle){if(v instanceof PrecisionRuler)((PrecisionRuler)v).orientation(angle);else if(v instanceof RotatingLabel)((RotatingLabel)v).orientation(angle);else if(v instanceof TextView)v.setRotation(angle);if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++)rotateStrip(group.getChildAt(i),angle);}}
    private int layoutWidth=-1,layoutHeight=-1,layoutQuarter=-1,motionGeneration;
    private void resize(boolean animate){
        Window w=getWindow();int width,height,q=0;
        if(owner instanceof MainActivity){MainActivity camera=(MainActivity)owner;RectF a=camera.menuArea(anchor,strip,tall);width=Math.round(a.width());height=Math.round(a.height());q=camera.uiQuarter();w.setLayout(-1,-1);w.setGravity(Gravity.TOP|Gravity.LEFT);WindowManager.LayoutParams attrs=w.getAttributes();attrs.x=0;attrs.y=0;w.setAttributes(attrs);Point rootOrigin=camera.rootScreenOrigin();int[] hostOrigin=new int[2];host.getLocationOnScreen(hostOrigin);FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(width,height);pp.leftMargin=Math.round(a.left)+rootOrigin.x-hostOrigin[0];pp.topMargin=Math.round(a.top)+rootOrigin.y-hostOrigin[1];panel.setLayoutParams(pp);panel.setPivotX(anchor.x-a.left);panel.setPivotY(anchor.y-a.top);}
        else{android.util.DisplayMetrics dm=owner.getResources().getDisplayMetrics();width=Math.min(dp(465),dm.widthPixels-dp(28));height=Math.min(dp(340),dm.heightPixels-dp(32));w.setLayout(-1,-1);panel.setLayoutParams(new FrameLayout.LayoutParams(width,height,Gravity.CENTER));panel.setPivotX(width/2f);panel.setPivotY(height/2f);}
        if(animate&&width==layoutWidth&&height==layoutHeight&&q==layoutQuarter)return;
        layoutWidth=width;layoutHeight=height;layoutQuarter=q;
        final int contentWidth=strip?width:(q&1)==0?width:height,contentHeight=strip?height:(q&1)==0?height:width;final float target=q*90;
        final int generation=++motionGeneration;
        Runnable apply=()->{body.setLayoutParams(new FrameLayout.LayoutParams(contentWidth,contentHeight,Gravity.CENTER));body.setRotation(strip?0:target);if(strip)rotateStrip(body,target);};
        body.animate().cancel();body.setTranslationX(0);body.setTranslationY(0);
        if(animate){long out=Math.max(40,Math.round(160*body.getAlpha()));body.animate().alpha(0f).setDuration(out).withEndAction(()->{
            if(generation!=motionGeneration||!isShowing())return;apply.run();body.animate().alpha(1f).setDuration(220).start();
        }).start();}
        else{apply.run();body.setAlpha(1f);}
    }

    static void dismissAll(Activity owner){for(GlassDialog dialog:new java.util.ArrayList<>(open.keySet()))if(dialog!=null&&dialog.owner==owner&&dialog.isShowing())dialog.dismissNow();}
    static void reflow(Activity owner){for(GlassDialog dialog:new java.util.ArrayList<>(open.keySet()))if(dialog!=null&&dialog.owner==owner&&dialog.isShowing())dialog.resize(true);}
    private void dismissNow(){closing=false;panel.animate().cancel();super.dismiss();}
    private void closeAnimated(Runnable after){if(closing)return;if(!isShowing()){if(after!=null)after.run();return;}closing=true;panel.animate().cancel();MenuMotion.exit(panel,()->{closing=false;GlassDialog.super.dismiss();if(after!=null)after.run();});}

    @Override public void dismiss(){closeAnimated(null);}
    private void runAction(Runnable action){closeAnimated(()->{GlassDialog previous=openingParent;openingParent=this;try{action.run();}finally{openingParent=previous;}});}
    private void runNavigation(Runnable action){
        closeForNavigation(1,()->{GlassDialog previous=openingParent;openingParent=this;try{action.run();}finally{openingParent=previous;}});
    }
    private void closeForNavigation(int direction,Runnable after){
        if(closing)return;closing=true;motionGeneration++;
        MenuMotion.slide(panel,body,direction,false,()->{closing=false;GlassDialog.super.dismiss();after.run();});
    }
    private void navigateBack(){cancel();}
    @Override public boolean onKeyDown(int key,KeyEvent event){if(owner instanceof MainActivity&&((MainActivity)owner).handleVolumeDown(key,event))return true;return super.onKeyDown(key,event);}
    @Override public boolean onKeyUp(int key,KeyEvent event){if(owner instanceof MainActivity&&((MainActivity)owner).handleVolumeUp(key,event))return true;return super.onKeyUp(key,event);}
    @Override public void onBackPressed(){navigateBack();}
    @Override public void cancel(){
        if(parent==null){closeAnimated(null);return;}
        closeForNavigation(-1,()->{if(!owner.isFinishing()&&!owner.isDestroyed()&&owner.getWindow().getDecorView().getWindowVisibility()==View.VISIBLE){parent.entryDirection=-1;parent.show();}});
    }
    @Override protected void onStop(){motionGeneration++;body.animate().cancel();MenuMotion.reset(panel);body.setAlpha(1f);body.setTranslationX(0);body.setTranslationY(0);closing=false;getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);open.remove(this);super.onStop();}
    @Override public void show(){super.show();applyViewBlur();getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backCallback);open.put(this,true);panel.setVisibility(View.INVISIBLE);resize(false);host.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener(){public void onGlobalLayout(){if(host.getWidth()==0||host.getHeight()==0)return;host.getViewTreeObserver().removeOnGlobalLayoutListener(this);if(!isShowing())return;resize(false);panel.setVisibility(View.VISIBLE);if(entryDirection==0)MenuMotion.enter(panel);else MenuMotion.slide(panel,body,entryDirection,true,null);}});}
}
