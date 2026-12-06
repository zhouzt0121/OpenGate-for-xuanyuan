package cn.opengatelab.camera;

import android.content.Context;import android.graphics.*;import android.view.*;import java.util.Locale;

/** Ruler with parameter steps supplied by its sheet. */
final class PrecisionRuler extends View {
    interface Listener{void changed(double value);}
    interface Label{String text(double value);}
    private final Paint paint=new Paint(3);private final double min,max;private final boolean logarithmic;private final Listener listener;private final Label label;private final double[] stops;private final boolean isoMode;private float angle;private double value;private float downX,lastX;private double dragDomain;private long downTime;private boolean moved,fineMode;
    PrecisionRuler(Context context,double lower,double upper,double initial,boolean log,Label formatter,Listener change,double[] steps,boolean iso){super(context);min=lower;max=upper;value=clamp(initial);logarithmic=log;label=formatter;listener=change;stops=steps;isoMode=iso;setMinimumHeight(dp(64));setContentDescription("连续参数刻度");}
    int dp(float n){return (int)(getResources().getDisplayMetrics().density*n);}
    double clamp(double v){return Math.max(min,Math.min(max,v));}
    double domain(double v){return logarithmic?Math.log(v)/Math.log(2):v;}
    double fromDomain(double v){return logarithmic?Math.pow(2,v):v;}
    double pixelsPerDomain(){return logarithmic?dp(95):dp(1600)/Math.max(.000001,max-min);}
    void orientation(float degrees){angle=degrees;invalidate();}
    void value(double v){value=clamp(v);invalidate();}
    double value(){return value;}
    @Override protected void onDraw(Canvas c){float w=getWidth(),h=getHeight(),cx=w/2f;double center=domain(value),scale=pixelsPerDomain();paint.setStyle(Paint.Style.FILL);paint.setShader(null);
        double desired=dp(12)/scale;double magnitude=Math.pow(10,Math.floor(Math.log10(Math.max(.0001,desired))));double ratio=desired/magnitude;double nice=(ratio<2?1:ratio<5?2:5)*magnitude;double step=logarithmic?1.0/12:Math.max(1,nice);long first=(long)Math.floor((center-w/2/scale)/step),last=(long)Math.ceil((center+w/2/scale)/step);
        if(stops!=null){float lastLabel=-Float.MAX_VALUE,lastTick=-Float.MAX_VALUE;double firstVisible=fromDomain(center-w/2/scale);int start=java.util.Arrays.binarySearch(stops,firstVisible);if(start<0)start=-start-1;for(int i=start;i<stops.length;i++){double mark=stops[i];if(mark<min||mark>max)continue;float x=cx+(float)((domain(mark)-center)*scale);if(x<0)continue;if(x>w)break;boolean major=isoMode?Math.round(mark)%200==0:i%3==0;if(x-lastTick<dp(3)&&!major)continue;lastTick=x;paint.setColor(major?0xE9E8EAEB:0x80D7D9DA);paint.setStrokeWidth(dp(1));c.drawLine(x,dp(24),x,dp(major?40:33),paint);if(major){paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(dp(9));String t=label.text(mark).replace("ISO ","");float half=paint.measureText(t)/2;if(x-half>=0&&x+half<=w&&x-half>lastLabel+dp(4)){if(((int)angle/90&1)==0)drawRotated(c,t,x,dp(56),9,angle);lastLabel=x+half;}}}}
        else for(long tick=first;tick<=last;tick++){double mark=fromDomain(tick*step);if(mark<min||mark>max)continue;float x=cx+(float)((tick*step-center)*scale);boolean major=logarithmic?tick%6==0:tick%5==0;paint.setColor(major?0xE9E8EAEB:0x80D7D9DA);paint.setStrokeWidth(dp(1));c.drawLine(x,dp(24),x,dp(major?40:33),paint);if(major){paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(dp(9));String t=label.text(mark);float half=paint.measureText(t)/2;if(x-half>=0&&x+half<=w)if(((int)angle/90&1)==0)drawRotated(c,t,x,dp(56),9,angle);}}
        paint.setColor(0xFFEEDBAD);c.drawRoundRect(new RectF(cx-dp(1),dp(19),cx+dp(1),dp(44)),dp(1),dp(1),paint);paint.setColor(Color.WHITE);paint.setTypeface(Typeface.create("sans-serif-medium",0));paint.setTextAlign(Paint.Align.CENTER);boolean sideways=((int)angle/90&1)!=0;drawRotated(c,label.text(value),sideways?cx+dp(26):cx,sideways?dp(36):dp(15),sideways?12:14,angle);
    }
    private void drawRotated(Canvas c,String text,float x,float y,float size,float rotation){paint.setTextSize(dp(size));int n=c.save();c.rotate(rotation,x,y-dp(size*.35f));c.drawText(text,x,y,paint);c.restoreToCount(n);}
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onTouchEvent(MotionEvent event){int action=event.getActionMasked();if(action==MotionEvent.ACTION_DOWN){getParent().requestDisallowInterceptTouchEvent(true);lastX=downX=event.getX();dragDomain=domain(value);downTime=event.getEventTime();moved=false;fineMode=false;return true;}if(action==MotionEvent.ACTION_MOVE){float x=event.getX(),delta=x-lastX;lastX=x;if(event.getPointerCount()>1||(!moved&&event.getEventTime()-downTime>450))fineMode=true;if(Math.abs(x-downX)>dp(3))moved=true;dragDomain=domain(clamp(fromDomain(dragDomain-delta/pixelsPerDomain()*(fineMode?.1:1))));value=clamp(fromDomain(dragDomain));listener.changed(value);invalidate();return true;}if(action==MotionEvent.ACTION_UP){if(!moved){double selected=fromDomain(domain(value)+(event.getX()-getWidth()/2f)/pixelsPerDomain());listener.changed(clamp(selected));performClick();}getParent().requestDisallowInterceptTouchEvent(false);return true;}if(action==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);return true;}return true;}
}
