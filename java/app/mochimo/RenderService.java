package app.mochimo;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.MediaCodec;
import android.net.Uri;
import android.os.*;
import java.io.File;
import java.util.concurrent.CancellationException;

// Foreground service keeps MochiMo rendering smoothly in the background with a live progress
// notification and Cancel button while the user switches to other apps.
public final class RenderService extends Service {
    static final String ACTION_START="app.mochimo.START_RENDER";
    static final String ACTION_CANCEL="app.mochimo.CANCEL_RENDER";
    private static final String CH_PROGRESS="mochimo_render";
    private static final String CH_DONE="mochimo_done";
    private static final int NOTIF_PROGRESS=41;
    private static final int NOTIF_DONE=42;

    interface Listener {
        void onStateChanged();
    }

    static final class JobState {
        volatile boolean running;
        volatile boolean finished;
        volatile boolean scan,preview,sound;
        volatile int percent,duplicates,cuts,method,origPos;
        volatile long beganMs;
        volatile String jobText="",label="",description="",report="",error="";
        volatile Uri output;
        volatile File draft;
        volatile Timeline timeline;
        volatile Render worker;
    }

    static volatile JobState current;
    private static volatile Listener listener;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static volatile Runnable pendingStart;
    private static volatile RenderService liveService;
    private static long lastNotifMs;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager nm;

    static void setListener(Listener l){listener=l;}
    static boolean isRunning(){JobState s=current;return s!=null&&s.running;}

    static void cancelActive(){
        JobState s=current;
        if(s!=null&&s.worker!=null)s.worker.canceled=true;
    }

    static void startJob(Context ctx,Uri source,boolean scan,boolean preview,int fromMs,int outMs,
                         int limitMs,float autoCleanThresh,int jellyMode,int fps,int slow,int method,float sensitivity,
                         boolean keepAudio,String label,int origPos){
        JobState st=new JobState();
        st.running=true;st.scan=scan;st.preview=preview;st.method=method;st.origPos=origPos;
        st.label=label;st.beganMs=SystemClock.elapsedRealtime();
        st.jobText=scan?"Scanning frames":preview?"Creating preview":"Rendering video";
        st.worker=new Render(scan,preview,fromMs,outMs,limitMs,autoCleanThresh,jellyMode);
        current=st;
        lastNotifMs=0L;

        final Context app=ctx.getApplicationContext();
        final String srcStr=source.toString();
        Runnable launch=()->{
            Thread t=new Thread(()->{
                try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);}
                catch(Throwable ignored){
                    try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_MORE_FAVORABLE);}
                    catch(Throwable ignored2){}
                }
                execute(app,Uri.parse(srcStr),st,fps,slow,method,sensitivity,keepAudio);
            },"MochiMo-render");
            t.setPriority(Math.min(Thread.MAX_PRIORITY,Thread.NORM_PRIORITY+2));
            t.start();
        };
        pendingStart=launch;

        Intent i=new Intent(ctx,RenderService.class).setAction(ACTION_START);
        try{
            if(Build.VERSION.SDK_INT>=26)ctx.startForegroundService(i);
            else ctx.startService(i);
        }catch(Exception e){
            // Start immediately if OEM blocks foreground service launch from current state.
            takeAndRunPending();
        }
    }

    private static synchronized void takeAndRunPending(){
        Runnable r=pendingStart;
        if(r!=null){pendingStart=null;r.run();}
    }

    private static void execute(Context app,Uri source,JobState st,int fps,int slow,int method,float sensitivity,boolean keepAudio){
        Render work=st.worker;
        try{
            Uri out=work.run(app,source,fps,slow,method,sensitivity,keepAudio,(p,d)->{
                if(work.canceled)return;
                st.percent=p;st.duplicates=d;
                notifyListener();
                updateServiceNotification(st);
            });
            st.timeline=work.timeline;
            st.duplicates=work.duplicates;
            st.cuts=work.cuts;
            st.sound=work.sound;
            String cutNote=work.cuts>0?"  ·  "+work.cuts+" cuts protected":"";
            String cleanNote=work.cleaned>0?"  ·  "+work.cleaned+" dead frames cleaned":"";
            st.report=(method==0?"":work.duplicates+" repeats in "+work.timeline.frames+" frames  ·  "+
                Math.round(100f*work.duplicates/Math.max(1,work.timeline.frames))+"%")+cutNote+cleanNote;
            if(st.report.startsWith("  ·  "))st.report=st.report.substring(5);
            if(!st.scan){
                st.output=out;
                st.draft=work.temp;
                st.description=st.label+"  ·  "+work.codecLabel+(work.sound?"  ·  AAC":"  ·  Silent")+
                    (st.preview?"":"  ·  "+android.text.format.Formatter.formatShortFileSize(app,work.temp.length()));
            }
            st.error="";
            st.percent=100;
            finishService(st,null);
        }catch(Throwable e){
            if(work.temp!=null&&work.temp.exists())work.temp.delete();
            String msg;
            if(e instanceof CancellationException)msg="Processing canceled.";
            else if(e instanceof OutOfMemoryError)msg="Not enough memory. Try a shorter clip.";
            else if(e instanceof MediaCodec.CodecException)msg="Codec error. Try a lower frame rate or shorter clip.";
            else msg=e.getMessage()==null||e.getMessage().isEmpty()?"Cannot process this clip.":e.getMessage();
            st.error=msg;
            finishService(st,e instanceof CancellationException?null:msg);
        }
    }

    private static void notifyListener(){
        Listener l=listener;
        if(l!=null)MAIN.post(l::onStateChanged);
    }

    private static void updateServiceNotification(JobState st){
        long now=SystemClock.elapsedRealtime();
        // Throttle binder IPC to 1 Hz so notification updates never contend with encoding.
        if(now-lastNotifMs<1000&&st.percent<99)return;
        lastNotifMs=now;
        RenderService svc=liveService;
        if(svc!=null)svc.postProgress(st);
    }

    private static void finishService(JobState st,String errMsg){
        st.running=false;
        st.finished=true;
        st.worker=null;
        pendingStart=null;
        RenderService svc=liveService;
        if(svc!=null){
            svc.releaseWake();
            if(errMsg!=null)svc.postDone("Render failed",errMsg);
            else if(!st.scan&&st.error.isEmpty())svc.postDone(st.preview?"Preview ready":"Render complete","Tap to review & save in MochiMo");
            svc.stopForeground(STOP_FOREGROUND_REMOVE);
            svc.stopSelf();
        }
        notifyListener();
    }

    private void ensureChannels(){
        if(Build.VERSION.SDK_INT<26||nm==null)return;
        if(nm.getNotificationChannel(CH_PROGRESS)==null){
            NotificationChannel prog=new NotificationChannel(CH_PROGRESS,"Background rendering",NotificationManager.IMPORTANCE_LOW);
            prog.setShowBadge(false);prog.setSound(null,null);prog.enableVibration(false);
            nm.createNotificationChannel(prog);
        }
        if(nm.getNotificationChannel(CH_DONE)==null){
            NotificationChannel done=new NotificationChannel(CH_DONE,"Render complete",NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(done);
        }
    }

    private PendingIntent openAppIntent(){
        Intent open=new Intent(this,Main.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this,1,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent cancelIntent(){
        Intent stop=new Intent(this,RenderService.class).setAction(ACTION_CANCEL);
        return PendingIntent.getService(this,2,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildProgressNotification(JobState st){
        String title=st==null?"Rendering video":st.jobText;
        int pct=st==null?0:st.percent;
        String text=pct+"%";
        if(st!=null){
            if(st.method!=0)text+="  ·  "+st.duplicates+" repeats";
            if(pct>=5){
                long sec=(SystemClock.elapsedRealtime()-st.beganMs)*(100-pct)/Math.max(1,pct)/1000;
                text+="  ·  ~"+sec+"s left";
            }
        }
        Notification.Builder b=Build.VERSION.SDK_INT>=26
            ?new Notification.Builder(this,CH_PROGRESS):new Notification.Builder(this);
        b.setSmallIcon(R.drawable.mochi)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(100,pct,pct==0)
            .setContentIntent(openAppIntent())
            .addAction(new Notification.Action.Builder(null,"Cancel",cancelIntent()).build());
        return b.build();
    }

    private void postProgress(JobState st){
        if(nm==null||st==null||!st.running)return;
        try{nm.notify(NOTIF_PROGRESS,buildProgressNotification(st));}catch(Exception ignored){}
    }

    private void postDone(String title,String body){
        if(nm==null)return;
        try{
            Notification.Builder b=Build.VERSION.SDK_INT>=26
                ?new Notification.Builder(this,CH_DONE):new Notification.Builder(this);
            b.setSmallIcon(R.drawable.mochi)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent());
            nm.notify(NOTIF_DONE,b.build());
        }catch(Exception ignored){}
    }

    private void acquireWake(){
        try{
            if(wakeLock==null){
                PowerManager pm=(PowerManager)getSystemService(Context.POWER_SERVICE);
                if(pm!=null)wakeLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MochiMo::render");
            }
            if(wakeLock!=null&&!wakeLock.isHeld())wakeLock.acquire(60*60*1000L);
        }catch(Exception ignored){}
    }

    private void releaseWake(){
        try{if(wakeLock!=null&&wakeLock.isHeld())wakeLock.release();}catch(Exception ignored){}
    }

    private void enterForeground(Notification notif){
        try{
            if(Build.VERSION.SDK_INT>=35){
                startForeground(NOTIF_PROGRESS,notif,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
            }else if(Build.VERSION.SDK_INT>=34){
                startForeground(NOTIF_PROGRESS,notif,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            }else{
                startForeground(NOTIF_PROGRESS,notif);
            }
        }catch(Exception e){
            android.util.Log.w("MochiMoService","Primary startForeground failed, retrying fallback",e);
            try{
                if(Build.VERSION.SDK_INT>=34)
                    startForeground(NOTIF_PROGRESS,notif,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
                else startForeground(NOTIF_PROGRESS,notif);
            }catch(Exception e2){
                android.util.Log.e("MochiMoService","Fallback startForeground failed",e2);
            }
        }
    }

    @Override public void onCreate(){
        super.onCreate();
        nm=(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannels();
        liveService=this;
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&ACTION_CANCEL.equals(intent.getAction())){
            cancelActive();
            if(current==null||!current.running){
                releaseWake();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        JobState st=current;
        acquireWake();
        enterForeground(buildProgressNotification(st));
        if(st==null||!st.running){
            releaseWake();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        // Launch render AFTER entering foreground so Android keeps higher CPU quota from frame 1.
        takeAndRunPending();
        return START_NOT_STICKY;
    }

    @Override public void onTimeout(int startId,int fgsType){
        cancelActive();
        releaseWake();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy(){
        if(liveService==this)liveService=null;
        releaseWake();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent){return null;}
}
