package cn.opengatelab.camera;
import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;

/** Parameter controls use labelled ruler steps; there is no numeric entry. */
final class PrecisionSheet {
 static int dp(Context c,float value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
 private static final double[] SHUTTER={24,25,30,40,48,50,60,80,100,120,125,160,200,240,250,320,400,480,500,640,800,960,1000,1250,1600,2000,2500,3200,4000,5000,6400,8000,10000,12500,16000,20000,25000,32000};
 static void show(Activity owner,String title,double min,double max,double initial,double step,boolean logarithmic,String unit,PrecisionRuler.Label formatter,DoubleConsumer change,Runnable automatic,boolean isAuto,Supplier<String> actual){show(owner,title,min,max,initial,step,logarithmic,unit,formatter,change,automatic,isAuto,actual,null);}
 static void show(Activity owner,String title,double min,double max,double initial,double step,boolean logarithmic,String unit,PrecisionRuler.Label formatter,DoubleConsumer change,Runnable automatic,boolean isAuto,Supplier<String> actual,java.util.function.DoubleSupplier autoValue){
  GlassDialog dialog=new GlassDialog(owner,title,true);LinearLayout box=new LinearLayout(owner);box.setOrientation(1);box.setPadding(dp(owner,3),0,dp(owner,3),0);boolean ev=unit.equals("EV");boolean[] auto={isAuto};double[] stops=unit.equals("ISO")?IsoSteps.values(min,max):unit.equals("快门")?RulerStops.within(min,max,SHUTTER):RulerStops.uniform(min,max,unit.equals("色温（K）")?25:Math.max(step,.000001));
  TextView readback=dialog.text(actual.get().replace("实际：",""),11);readback.setTextColor(0xFFD1D4D5);readback.setPadding(0,0,0,dp(owner,3));
  TextView mode=dialog.text(ev?"0":"A",19);mode.setGravity(Gravity.CENTER);mode.setContentDescription(ev?"曝光归零":"自动／手动");styleMode(mode,isAuto);
  PrecisionRuler[] holder=new PrecisionRuler[1];DoubleConsumer apply=value->{double selected;
   selected=RulerStops.nearest(value,stops);
   selected=Math.max(min,Math.min(max,selected));holder[0].value(selected);auto[0]=false;styleMode(mode,false);change.accept(selected);
  };
  PrecisionRuler ruler=new PrecisionRuler(owner,min,max,initial,logarithmic,formatter,apply::accept,stops,unit.equals("ISO"));holder[0]=ruler;LinearLayout controls=new LinearLayout(owner);controls.setGravity(Gravity.CENTER_VERTICAL);controls.addView(mode,new LinearLayout.LayoutParams(dp(owner,40),dp(owner,40)));LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(0,dp(owner,64),1);rp.leftMargin=dp(owner,8);controls.addView(ruler,rp);box.addView(controls);
  mode.setOnClickListener(v->{auto[0]=!auto[0];if(auto[0]){automatic.run();styleMode(mode,true);}else apply.accept(ruler.value());});
  dialog.content(box);Handler ui=new Handler(Looper.getMainLooper());Runnable refresh=new Runnable(){public void run(){if(!dialog.isShowing())return;String v=actual.get().replace("实际：","");if(!readback.getText().toString().equals(v))readback.setText(v);if(auto[0]&&autoValue!=null){double observed=autoValue.getAsDouble();if(Double.isFinite(observed))ruler.value(observed);}ruler.setContentDescription(title+" "+v);ui.postDelayed(this,100);}};dialog.setOnDismissListener(d->ui.removeCallbacks(refresh));dialog.show();ui.post(refresh);
 }
 private static void styleMode(TextView view,boolean active){GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setColor(0xFF303433);view.setTextColor(active?0xFFEEDBAD:Color.WHITE);view.setBackground(circle);}
 static String number(double value){if(Math.abs(value-Math.rint(value))<.00001)return String.format(Locale.US,"%.0f",value);return String.format(Locale.US,"%.2f",value).replaceAll("0+$","").replaceAll("\\.$","");}
}
