package cn.opengatelab.camera;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import java.util.function.Consumer;

/** Serial camera ownership; the UI never joins a worker that may be saving a movie. */
final class CameraWorker {
    private final Handler main=new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler handler;
    private volatile boolean stopping;

    boolean stopping(){return stopping;}
    Handler start(){
        if(stopping)throw new IllegalStateException("Camera cleanup is still running");
        if(handler==null){
            thread=new HandlerThread("CameraControl",android.os.Process.THREAD_PRIORITY_DISPLAY);
            thread.start();handler=new Handler(thread.getLooper());
        }
        return handler;
    }
    void stop(Runnable cleanup,Runnable complete,Consumer<Exception> failure){
        if(stopping)return;
        if(handler==null){complete.run();return;}
        stopping=true;
        Handler oldHandler=handler;HandlerThread oldThread=thread;
        oldHandler.post(()->{
            try{cleanup.run();}catch(Exception e){failure.accept(e);}
            finally{
                oldHandler.removeCallbacksAndMessages(null);
                oldThread.quitSafely();
                main.post(()->{handler=null;thread=null;stopping=false;complete.run();});
            }
        });
    }
}
