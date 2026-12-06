package cn.opengatelab.camera;

final class OrientationMath {
    static int imageRotation(int displayQuarterTurns){return (450-displayQuarterTurns*90)%360;}
    // The rear panel faces the opposite side of the device: its rotation sign
    // is reversed. Sharing the primary formula inverts the landscape image.
    static int rearImageRotation(int displayQuarterTurns){return (90+displayQuarterTurns*90)%360;}
    /** The secondary panel may keep rotation zero in its own display group. */
    static int rearImageRotation(int primaryQuarterTurns,int panelQuarterTurns){
        return (imageRotation(panelQuarterTurns)+180*(primaryQuarterTurns&1))%360;
    }
    static boolean portrait(int imageRotation){return imageRotation%180!=0;}
    static int sourceAngle(int imageRotation,boolean front){return front?(360-imageRotation)%360:imageRotation;}
    /** Inverse of presentation rotation and user-facing horizontal mirror. */
    static float[] sensorPoint(float x,float y,int angle,boolean mirror){if(mirror)x=1-x;switch((angle+360)%360){case 90:return new float[]{y,1-x};case 180:return new float[]{1-x,1-y};case 270:return new float[]{1-y,x};default:return new float[]{x,y};}}
    static float[] viewPoint(float u,float v,int angle,boolean mirror){float x=u,y=v;switch((angle+360)%360){case 90:x=1-v;y=u;break;case 180:x=1-u;y=1-v;break;case 270:x=v;y=1-u;break;}if(mirror)x=1-x;return new float[]{x,y};}
}
