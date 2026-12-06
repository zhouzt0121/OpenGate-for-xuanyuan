package cn.opengatelab.camera;
import android.content.Context;import android.graphics.*;import java.util.Locale;
/** One type treatment and frosted red pill for both displays. */
final class RecordingBadge {
 static String label(long milliseconds){long s=Math.max(0,milliseconds)/1000;return s>=3600?String.format(Locale.US,"%02d:%02d:%02d",s/3600,s/60%60,s%60):String.format(Locale.US,"%02d:%02d",s/60,s%60);}
 static void draw(Context context,Canvas c,Paint p,float x,float y,long elapsed){
  float d=context.getResources().getDisplayMetrics().density;p.setShader(null);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextSize(15*context.getResources().getDisplayMetrics().scaledDensity);p.setTextAlign(Paint.Align.CENTER);String text=label(elapsed);Paint.FontMetrics f=p.getFontMetrics();float width=Math.max(68*d,p.measureText(text)+22*d),height=f.descent-f.ascent+12*d;
  RectF b=new RectF(x-width/2,y-height/2,x+width/2,y+height/2);LiquidGlass.drawRecording(c,p,b,22*d);p.setShader(null);p.setColor(Color.WHITE);p.setStyle(Paint.Style.FILL);p.setTextSize(15*context.getResources().getDisplayMetrics().scaledDensity);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextAlign(Paint.Align.CENTER);c.drawText(text,x,y-(f.ascent+f.descent)/2,p);
 }
}
