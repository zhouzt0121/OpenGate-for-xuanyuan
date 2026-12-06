package cn.opengatelab.camera;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;

/** Shared appearance for the primary and rear recording controls. */
final class RecordControl {
    static void draw(Canvas c,Paint p,float x,float y,float density,boolean recording,boolean busy){
        float ring=Math.round(30*density),inner=Math.round(24*density),square=Math.round(12*density),corner=Math.round(4*density);
        p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setColor(Color.WHITE);p.setStrokeWidth(Math.round(2.5f*density));c.drawCircle(x,y,ring,p);
        p.setStyle(Paint.Style.FILL);p.setColor(busy?0xFF666B6E:0xFFF14C5B);
        if(recording)c.drawRoundRect(x-square,y-square,x+square,y+square,corner,corner,p);else c.drawCircle(x,y,inner,p);
        if(busy){float r=Math.round(33*density);p.setStyle(Paint.Style.STROKE);p.setColor(0xFFE3E6E7);p.setStrokeWidth(Math.round(2*density));c.drawArc(x-r,y-r,x+r,y+r,(SystemClock.uptimeMillis()%1000)*.36f,85,false,p);p.setStyle(Paint.Style.FILL);}
    }
}
