package cn.opengatelab.camera;

/** The dock follows the physical charging-port edge, in natural device coordinates. */
final class DockGeometry {
    static float[] point(float x,float y,int q,float nw,float nh){switch(q&3){case 1:return new float[]{y,nw-x};case 2:return new float[]{nw-x,nh-y};case 3:return new float[]{nh-y,x};default:return new float[]{x,y};}}
    static float[] layout(float w,float h,int q,float d,float sl,float st,float sr,float sb){
        float nw=(q&1)==0?w:h,nh=(q&1)==0?h:w;
        float nl=q==0?sl:q==1?sb:q==2?sr:st,nr=q==0?sr:q==1?st:q==2?sl:sb,nb=q==0?sb:q==1?sr:q==2?st:sl;
        float l=nl+12*d,r=nw-nr-12*d,cx=(l+r)/2,cy=nh-nb-57*d;
        float[] a=point(l,cy-45*d,q,nw,nh),b=point(r,cy+45*d,q,nw,nh),c=point(cx,cy,q,nw,nh),f=point((l+cx-44*d)/2,cy,q,nw,nh),back=point((cx+44*d+r)/2,cy,q,nw,nh);
        return new float[]{Math.min(a[0],b[0]),Math.min(a[1],b[1]),Math.max(a[0],b[0]),Math.max(a[1],b[1]),c[0],c[1],f[0],f[1],back[0],back[1]};
    }
}
