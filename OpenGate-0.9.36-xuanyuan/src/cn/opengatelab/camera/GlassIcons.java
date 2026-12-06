package cn.opengatelab.camera;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import java.util.HashMap;

/** Official Material Symbols Rounded vector assets; cached after inflation. */
final class GlassIcons {
    private final Context context;
    private final HashMap<String,Drawable> cache=new HashMap<>();
    GlassIcons(Context owner){context=owner;}
    private Drawable icon(String name){
        Drawable value=cache.get(name);if(value!=null)return value;
        int id=context.getResources().getIdentifier("ic_glass_"+name,"drawable",context.getPackageName());
        if(id==0)return null;value=context.getDrawable(id).mutate();value.setTint(Color.WHITE);cache.put(name,value);return value;
    }
    void draw(Canvas canvas,String name,float cx,float cy,float size,int alpha){draw(canvas,name,cx,cy,size,alpha,Color.WHITE);}
    void draw(Canvas canvas,String name,float cx,float cy,float size,int alpha,int color){
        Drawable d=icon(name);if(d==null)return;int saved=canvas.save();float aspect=d.getIntrinsicWidth()/(float)Math.max(1,d.getIntrinsicHeight());float w=aspect<1?size*aspect:size,h=aspect<1?size:size/aspect;canvas.translate(cx-w/2,cy-h/2);
        d.setBounds(0,0,Math.round(w),Math.round(h));d.setTint(color);d.setAlpha(alpha);d.draw(canvas);d.setTint(Color.WHITE);canvas.restoreToCount(saved);
    }
    View view(String name,int dp){return new View(context){protected void onDraw(Canvas canvas){GlassIcons.this.draw(canvas,name,getWidth()/2f,getHeight()/2f,dp*getResources().getDisplayMetrics().density,255);}};}
    static String forLabel(String label){
        if(label.contains("直方")||label.contains("曝光辅助"))return "equalizer";
        if(label.contains("斑马"))return "brightness_6";
        if(label.contains("九宫"))return "grid_on";
        if(label.contains("镜像"))return "flip";
        if(label.contains("主屏"))return "screen_lock_portrait";
        if(label.contains("背屏"))return "phone_back";
        if(label.contains("录音")||label.contains("原声")||label.contains("麦克风"))return "mic";
        if(label.contains("报告")||label.contains("复制"))return "description";
        if(label.contains("LOFIC"))return "contrast";
        if(label.contains("降噪"))return "blur_on";
        if(label.contains("杜比"))return "dv";
        if(label.contains("HDR")||label.contains("HLG"))return "hdr_on";
        if(label.contains("SDR")||label.contains("色彩"))return "palette";
        if(label.contains("帧"))return "speed";
        if(label.contains("Open Gate")||label.contains("16:9")||label.contains("1080")||label.contains("4K"))return "aspect_ratio";
        if(label.contains("镜头")||label.contains("主摄")||label.contains("广角")||label.contains("长焦")||label.contains("码率")||label.contains("Mbps"))return "videocam";
        if(label.contains("焦点")||label.contains("对焦"))return "center_focus_strong";
        if(label.contains("快门"))return "shutter_speed";
        if(label.contains("白平衡"))return "wb_sunny";
        if(label.contains("曝光")||label.contains("测光"))return "exposure";
        if(label.contains("自动")||label.contains("系统默认"))return "auto_awesome";
        if(label.contains("设置"))return "settings";
        return "tune";
    }
}
