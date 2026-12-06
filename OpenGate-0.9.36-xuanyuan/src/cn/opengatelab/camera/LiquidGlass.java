package cn.opengatelab.camera;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.util.*;

/** Neutral frosted material. Scene defocus comes from the compositor. */
final class LiquidGlass extends Drawable {
    private static final int RECORDING_RED_TOP=0xD8C22935,RECORDING_RED_BOTTOM=0xE4761825;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius;private final boolean selected,panel,recording;private int alpha=255;
    LiquidGlass(Context context,float corner,boolean active,boolean large){this(context,corner,active,large,false);}
    private LiquidGlass(Context context,float corner,boolean active,boolean large,boolean red){radius=corner*context.getResources().getDisplayMetrics().density;selected=active;panel=large;recording=red;}
    static Drawable recordingBadge(Context context){return new LiquidGlass(context,22,true,false,true);}
    static Shader recordingGradient(float top,float bottom){return new LinearGradient(0,top,0,bottom,RECORDING_RED_TOP,RECORDING_RED_BOTTOM,Shader.TileMode.CLAMP);}
    @Override public void draw(Canvas c){RectF b=new RectF(getBounds());draw(c,paint,b,radius,selected,panel,recording,alpha);}
    @Override public void getOutline(Outline o){if(!getBounds().isEmpty())o.setRoundRect(getBounds(),radius);o.setAlpha(alpha/255f);}
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] state){invalidateSelf();return true;}
    @Override public void setHotspot(float x,float y){invalidateSelf();}
    @Override public void setAlpha(int a){alpha=a;invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    private static final LinkedHashMap<Long,ArrayList<Material>> cache=new LinkedHashMap<>();
    private static final Bitmap grain=grain();
    private static Bitmap grain(){int[] p=new int[32*32];Random r=new Random(84);for(int i=0;i<p.length;i++)p[i]=r.nextBoolean()?0x02FFFFFF:0x02000000;return Bitmap.createBitmap(p,32,32,Bitmap.Config.ARGB_8888);}
    private static Material material(float w,float h,float radius,boolean selected,boolean panel,boolean recording){
        long key=((long)Float.floatToIntBits(w)<<32)|(Float.floatToIntBits(h)&0xffffffffL);ArrayList<Material> variants=cache.get(key);
        if(variants==null){if(cache.size()>=128)cache.remove(cache.keySet().iterator().next());variants=new ArrayList<>();cache.put(key,variants);}
        for(Material m:variants)if(m.radius==radius&&m.selected==selected&&m.panel==panel&&m.recording==recording)return m;
        Material m=new Material(w,h,radius,selected,panel,recording);variants.add(m);return m;
    }
    private static final class Material {
        final float radius,d;final boolean selected,panel,recording;final RectF bounds,edgeBounds,innerBounds;final Path clip=new Path();
        final Shader base,edge,texture;
        Material(float w,float h,float r,boolean active,boolean large,boolean red){
            radius=r;selected=active;panel=large;recording=red;d=Math.max(1,r/(large?36f:16f));bounds=new RectF(0,0,w,h);
            edgeBounds=new RectF(d*.45f,d*.45f,w-d*.45f,h-d*.45f);innerBounds=new RectF(d*1.05f,d*1.05f,w-d*1.05f,h-d*1.05f);clip.addRoundRect(bounds,r,r,Path.Direction.CW);
            int top=red?RECORDING_RED_TOP:active?0xB05E6264:large?0xAF474C50:0xB1484D50;
            int bottom=red?RECORDING_RED_BOTTOM:active?0xD5393C3E:large?0xED28292A:0xDC292C2E;
            base=new LinearGradient(0,0,0,h,new int[]{top,bottom},null,Shader.TileMode.CLAMP);
            edge=new LinearGradient(0,0,w,h,new int[]{0x7CFFFFFF,0x19FFFFFF,0x0FFFFFFF,0x55FFFFFF},new float[]{0,.35f,.72f,1},Shader.TileMode.CLAMP);
            texture=new BitmapShader(grain,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT);
        }
        void draw(Canvas c,Paint p,int alpha){
            p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);p.setAlpha(alpha);p.setShader(base);c.drawRoundRect(bounds,radius,radius,p);
            int saved=c.save();c.clipPath(clip);p.setShader(texture);c.drawRect(bounds,p);c.restoreToCount(saved);
            rim(c,p,alpha);
        }
        void rim(Canvas c,Paint p,int alpha){
            p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setColor(0x0DFFFFFF);p.setAlpha(alpha*13/255);p.setStrokeWidth(d*2.2f);c.drawRoundRect(innerBounds,Math.max(0,radius-d),Math.max(0,radius-d),p);
            p.setColor(Color.WHITE);p.setAlpha(alpha);p.setShader(edge);p.setStrokeWidth(d*.8f);c.drawRoundRect(edgeBounds,Math.max(0,radius-d*.45f),Math.max(0,radius-d*.45f),p);
            p.setShader(null);p.setColor(0x13FFFFFF);p.setAlpha(alpha*19/255);p.setStrokeWidth(d*.6f);c.drawRoundRect(innerBounds,Math.max(0,radius-d),Math.max(0,radius-d),p);
            p.setStyle(Paint.Style.FILL);p.setAlpha(255);p.setShader(null);
        }
    }
    private static void draw(Canvas c,Paint p,RectF b,float r,boolean selected,boolean panel,boolean recording,int alpha){
        if(b.width()<=0||b.height()<=0)return;int saved=c.save();c.translate(b.left,b.top);material(b.width(),b.height(),r,selected,panel,recording).draw(c,p,alpha);c.restoreToCount(saved);
    }
    static void drawRecording(Canvas c,Paint p,RectF b,float radius){draw(c,p,b,radius,true,false,true,255);}
    static void iconWell(Canvas c,Paint p,float cx,float cy,float r,boolean active){
        p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(active?0xA01D2326:0x7514181B);c.drawCircle(cx,cy,r,p);
        if(active){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,r*.035f));p.setColor(0x55FFFFFF);c.drawCircle(cx,cy,r,p);p.setStyle(Paint.Style.FILL);}
    }
}
