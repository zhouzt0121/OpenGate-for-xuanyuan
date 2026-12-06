package cn.opengatelab.camera;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/** UI-only spring response inspired by Clean Your TV. Camera frames are never animated. */
final class MenuMotion {
    static final int ENTER_MS=340,EXIT_MS=320;
    static final Interpolator ENTER=input->response(input);
    static final Interpolator EXIT=new PathInterpolator(.4f,0f,.2f,1f);
    static float response(float progress){
        if(progress<=0)return 0;
        if(progress>=1)return 1;
        return (float)(spring(progress*ENTER_MS/1000.0)/spring(ENTER_MS/1000.0));
    }
    private static double spring(double seconds){
        // A more restrained response than the TV's focus highlight: no large bounce.
        double omega=Math.sqrt(440),damping=.9,decay=damping*omega;
        double frequency=omega*Math.sqrt(1-damping*damping);
        return 1-Math.exp(-decay*seconds)*(Math.cos(frequency*seconds)+decay/frequency*Math.sin(frequency*seconds));
    }
    static void reset(View panel){
        panel.animate().cancel();panel.animate().setUpdateListener(null).withEndAction(null);
        panel.setAlpha(1);panel.setScaleX(1);panel.setScaleY(1);
    }
    static void enter(View panel){
        reset(panel);
        if(!ValueAnimator.areAnimatorsEnabled())return;
        panel.setAlpha(0);panel.setScaleX(.04f);panel.setScaleY(.04f);
        panel.animate().scaleX(1).scaleY(1).setDuration(ENTER_MS).setInterpolator(ENTER)
            .setUpdateListener(a->panel.setAlpha(Math.min(1f,Math.max(0f,(panel.getScaleX()-.04f)/.45f))))
            .withEndAction(()->reset(panel)).start();
    }
    static void exit(View panel,Runnable complete){
        panel.animate().cancel();
        if(!ValueAnimator.areAnimatorsEnabled()){reset(panel);complete.run();return;}
        final float startAlpha=panel.getAlpha();
        panel.animate().scaleX(.04f).scaleY(.04f).setDuration(EXIT_MS).setInterpolator(EXIT)
            .setUpdateListener(a->{float fade=Math.min(1f,a.getAnimatedFraction()/.8f);panel.setAlpha(startAlpha*(1f-fade*fade*(3f-2f*fade)));})
            .withEndAction(complete).start();
    }
    static void slide(View panel,View content,int direction,boolean entering,Runnable complete){
        panel.animate().cancel();content.animate().cancel();
        panel.animate().setUpdateListener(null).withEndAction(null);
        panel.setScaleX(1);panel.setScaleY(1);
        float distance=24*panel.getResources().getDisplayMetrics().density;
        // Travel along the content's reading direction when the phone is rotated.
        double angle=Math.toRadians(content.getRotation());
        float dx=(float)Math.cos(angle)*distance*direction;
        float dy=(float)Math.sin(angle)*distance*direction;
        if(!ValueAnimator.areAnimatorsEnabled()){
            panel.setAlpha(1);content.setTranslationX(0);content.setTranslationY(0);
            if(complete!=null)complete.run();return;
        }
        if(entering){panel.setAlpha(0);content.setTranslationX(dx);content.setTranslationY(dy);}
        long duration=entering?300:200;
        Interpolator curve=entering?ENTER:EXIT;
        content.animate().translationX(entering?0:-dx).translationY(entering?0:-dy)
            .setDuration(duration).setInterpolator(curve).start();
        panel.animate().alpha(entering?1:0).setDuration(duration).setInterpolator(curve)
            .withEndAction(complete).start();
    }
}
