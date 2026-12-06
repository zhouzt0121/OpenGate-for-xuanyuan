package cn.opengatelab.camera;

/** A failed stop must not skip release of that resource or the remaining resources. */
final class ResourceCleanup {
    interface Action {void run() throws Exception;}
    static void run(Action... actions){
        for(Action action:actions){try{action.run();}catch(Exception ignored){}}
    }
}
