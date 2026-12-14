package com.qiyi.board.assist;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.display.*;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.*;
import android.os.*;
import android.provider.Settings;
import android.view.Display;
import android.widget.Toast;
import com.qiyi.board.R;
import com.qiyi.board.engine.*;
import com.qiyi.board.model.*;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.settings.SearchSettingsStore;
import com.qiyi.board.vision.BoardReader;
import com.qiyi.board.vision.TurnRing;
import java.util.Arrays;

/** One foreground, opt-in, RAM-only projection. UI and recommendation state stay on main. */
public final class GuideService extends Service {
    static volatile boolean running,suspended;
    private static final String CHANNEL="screen_guide_310", STOP="com.qiyi.xiangqi.guide_stop";
    private static final int NOTE=310;
    // A calibration never goes through a Bundle, file or backup. Only the next explicit start can consume it.
    private static TemplateBoard pendingTemplate;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final HandlerThread worker=new HandlerThread("qiyi-screen",android.os.Process.THREAD_PRIORITY_BACKGROUND);
    private Handler vision;
    private GuideOverlay overlay;
    private MediaProjection projection;
    private VirtualDisplay virtual;
    private ImageReader reader;
    private EngineBridge engine;
    private ScreenCoach coach;
    private Point screenSize,frame;
    private int rotation;
    private volatile boolean closed,reading;
    private volatile long generation;
    private int[] pixels;
    private boolean registered;
    private final FramePacer pacer=new FramePacer(240);
    private final Runnable readLatest=()->receive(reader);
    private TemplateBoard template;
    private final BroadcastReceiver lockReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))end(null);}
    };
    private final MediaProjection.Callback projectionEvents=new MediaProjection.Callback(){
        @Override public void onStop(){end(null);}
        @Override public void onCapturedContentResize(int w,int h){
            if(!closed && (w!=screenSize.x || h!=screenSize.y))end("共享区域不是原全屏，请重新授权");
        }
        @Override public void onCapturedContentVisibilityChanged(boolean visible){
            if(!visible && !closed)end("共享画面已隐藏");
        }
    };
    static Point screen(Context c){
        Point size=new Point();
        c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size);
        return size;
    }
    static Point resolution(Point size){
        float ratio=Math.min(1f,Math.min(800f/size.x,1900f/size.y));
        return new Point(Math.round(size.x*ratio),Math.round(size.y*ratio));
    }
    static void start(Activity host,Intent grant,int side,int turn,int policy,TemplateBoard template){
        if(running)return;
        pendingTemplate=template;
        try {
            host.startForegroundService(new Intent(host,GuideService.class).putExtra("grant",grant)
                    .putExtra("side",side).putExtra("turn",turn).putExtra("policy",policy)
                    .putExtra("learned",template!=null));
        }catch(RuntimeException e){pendingTemplate=null;throw e;}
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null || STOP.equals(intent.getAction())){end(null);return START_NOT_STICKY;}
        if(running || closed)return START_NOT_STICKY;
        running=true;suspended=false;
        template=pendingTemplate;pendingTemplate=null;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,getString(R.string.guide_channel),NotificationManager.IMPORTANCE_LOW));
            startForeground(NOTE,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            if(!Settings.canDrawOverlays(this) || !nm.areNotificationsEnabled()
                    || nm.getNotificationChannel(CHANNEL).getImportance()==NotificationManager.IMPORTANCE_NONE)
                throw new IllegalStateException("缺少悬浮窗或通知权限");
            if(intent.getBooleanExtra("learned",false) && template==null)throw new IllegalStateException("模板已失效");
            Intent grant=intent.getParcelableExtra("grant");
            if(grant==null)throw new IllegalArgumentException("屏幕授权无效");
            screenSize=screen(this);frame=resolution(screenSize);rotation=rotation();
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK,grant);
            if(projection==null)throw new IllegalStateException("屏幕授权无效");
            projection.registerCallback(projectionEvents,main);
            IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if(Build.VERSION.SDK_INT>=33)registerReceiver(lockReceiver,filter,RECEIVER_NOT_EXPORTED);
            else registerReceiver(lockReceiver,filter);
            registered=true;
            worker.start();vision=new Handler(worker.getLooper());
            reader=ImageReader.newInstance(frame.x,frame.y,PixelFormat.RGBA_8888,3);
            reader.setOnImageAvailableListener(source->{
                if(closed || !reading)return;
                long delay=pacer.onAvailable(SystemClock.elapsedRealtime());
                if(delay>=0)vision.postDelayed(readLatest,delay);
            },vision);
            virtual=projection.createVirtualDisplay("棋弈 · 练习指路",frame.x,frame.y,
                    Math.max(1,Math.round(getResources().getDisplayMetrics().densityDpi*frame.x/(float)screenSize.x)),
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,null,null,vision);
            if(virtual==null)throw new IllegalStateException("无法建立显示源");
            overlay=new GuideOverlay(this,this::toggle,this::resync,()->end(null),this::chooseTurn);
            overlay.show();overlay.status("准备引擎",false);
            engine=EngineInstaller.create(this,BoardKind.XIANGQI);
            int side=intent.getIntExtra("side",0),turn=intent.getIntExtra("turn",-1),policy=intent.getIntExtra("policy",1);
            if(turn<0 || turn>1 || side<0 || side>2 || policy<0 || policy>2)throw new IllegalArgumentException("请确认轮次");
            coach=new ScreenCoach(engine,new SearchSettingsStore(this).load(),main::post,overlay,
                    turn==0?Piece.Kind.RED:Piece.Kind.BLACK,side==0?null:side==1?Piece.Kind.RED:Piece.Kind.BLACK,
                    PracticeGame.Policy.values()[policy]);
            vision.post(()->{
                try{
                    String error=new EngineAssets(this).install(null);
                    main.post(()->{
                        if(closed)return;
                        if(error!=null || !engine.isAvailable()){end("引擎未就绪，请返回棋桌检查资源");return;}
                        ready=true;
                        if(!suspended){overlay.status("等待棋盘",false);enable();}
                    });
                }catch(RuntimeException e){main.post(()->end("引擎初始化失败"));}
            });
            main.postDelayed(health,1500);
        }catch(RuntimeException | OutOfMemoryError e){end("识屏启动失败，请检查通知、悬浮窗及共享授权");}
        return START_NOT_STICKY;
    }
    private boolean ready;
    private int rotation(){return getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRotation();}
    private final Runnable health=new Runnable(){
        @Override public void run(){
            if(closed)return;
            try{
                NotificationManager manager=getSystemService(NotificationManager.class);
                if(!manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL).getImportance()==NotificationManager.IMPORTANCE_NONE
                        || !Settings.canDrawOverlays(GuideService.this) || getSystemService(KeyguardManager.class).isKeyguardLocked()
                        || !screenSize.equals(screen(GuideService.this)) || rotation!=rotation()){
                    end("屏幕或权限已变化，请重新启动");return;
                }
                if(reading && coach.paused())suspend(true);
                main.postDelayed(this,1500);
            }catch(RuntimeException e){end(null);}
        }
    };
    @Override public void onConfigurationChanged(Configuration cfg){
        super.onConfigurationChanged(cfg);
        if(screenSize!=null && (!screenSize.equals(screen(this)) || rotation!=rotation()))end("方向变化，请重新启动识屏");
    }
    private Notification notification(){
        int flags=PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,GuideActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,GuideService.class).setAction(STOP),flags);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_guide)
                .setContentTitle(getString(R.string.guide_channel)).setOngoing(true).setOnlyAlertOnce(true)
                .setContentText(getString(suspended?R.string.guide_paused:R.string.guide_notice))
                .setContentIntent(open).addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this,R.drawable.ic_guide),getString(R.string.guide_stop),stop).build()).build();
    }
    private void notifyState(){
        try{getSystemService(NotificationManager.class).notify(NOTE,notification());}
        catch(SecurityException e){end("通知权限已关闭");}
    }
    private void enable(){
        long target=++generation;
        vision.post(()->{
            if(closed || generation!=target)return;
            vision.removeCallbacks(readLatest);pacer.reset();
            try (Image stale=reader.acquireLatestImage()) { /* drain frames queued before pause */ }
            catch(RuntimeException error){main.post(()->end("采集源不可用"));return;}
            main.post(()->{
                if(closed || generation!=target || suspended)return;
                try {reading=true;virtual.setSurface(reader.getSurface());}
                catch(RuntimeException error){end("无法恢复共享");}
            });
        });
    }
    // Static apps can stop producing frames. Reattach once to request a real second sample,
    // rather than counting the cached last image as independent evidence.
    private final Runnable confirmStill=()->{
        if(closed || !reading || suspended)return;
        try {virtual.setSurface(null);virtual.setSurface(reader.getSurface());}
        catch(RuntimeException e){end("无法复核共享画面");}
    };
    private void suspend(boolean automatic){
        if(closed)return;
        reading=false;generation++;suspended=true;
        main.removeCallbacks(confirmStill);
        if(!automatic)coach.pause();
        if(virtual!=null)virtual.setSurface(null);
        vision.post(this::wipe);notifyState();
    }
    private void toggle(){
        if(closed)return;
        try{
            if(!suspended){suspend(false);return;}
            coach.resume();
            if(coach.paused()){Toast.makeText(this,coach.reason(),Toast.LENGTH_LONG).show();return;}
            suspended=false;
            if(ready)enable();else overlay.status("准备引擎",false);
            notifyState();
        }catch(RuntimeException e){end("共享已中断");}
    }
    private void chooseTurn(Piece.Kind turn){
        if(closed || !suspended || coach==null)return;
        try {
            coach.chooseTurn(turn);
            if(coach.paused())return;
            suspended=false;
            if(ready)enable();else overlay.status("准备引擎",false);
            notifyState();
        }catch(RuntimeException error){end("共享已中断");}
    }
    private void resync(){
        if(closed)return;
        try{startActivity(new Intent(this,GuideActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));}
        catch(RuntimeException ignored){Toast.makeText(this,"请回到棋弈重新启动",Toast.LENGTH_LONG).show();}
        end(null);
    }
    private void receive(ImageReader source){
        pacer.onRead(SystemClock.elapsedRealtime());
        if(closed || !reading)return;
        long current=generation;
        try(Image image=source.acquireLatestImage()){
            if(closed || image==null || !reading)return;
            int w=image.getWidth(),h=image.getHeight();
            if(w!=frame.x || h!=frame.y){main.post(()->end("共享尺寸已改变"));return;}
            Image.Plane plane=image.getPlanes()[0];
            if(pixels==null)pixels=new int[w*h];
            FramePixels.read(plane.getBuffer(),w,h,plane.getRowStride(),plane.getPixelStride(),pixels);
            if(!reading || current!=generation)return;
            if(template!=null){
                String cells=template.read(pixels,w,h);
                deliver(current,cells,template.blackBottom(),template.corners(),
                        cells==null?"模板匹配不稳定，请确认皮肤、方向和网格位置。":null,null);
            }else{
                BoardReader.Result r=BoardReader.read(pixels,w,h,null);
                String problem=r.problem();
                Piece.Kind clock=problem==null?TurnRing.detect(pixels,w,h,r.corners,r.blackBottom):null;
                deliver(current,problem==null?r.cells:null,r.blackBottom,r.corners,problem,clock);
            }
        }catch(RuntimeException | OutOfMemoryError e){if(!closed)main.post(()->end("采集画面异常，已停止"));}
        finally{if(pixels!=null)Arrays.fill(pixels,0);}
    }
    private void deliver(long current,String cells,boolean flipped,float[] corners,String problem,Piece.Kind clock){
        float[] bounds=FramePixels.scale(corners,frame.x,frame.y,screenSize.x,screenSize.y);
        main.post(()->{
            if(closed || !reading || generation!=current)return;
            try {
                main.removeCallbacks(confirmStill);
                coach.capture(cells,flipped,bounds,problem,clock);
                if(coach.paused())suspend(true);
                else if(coach.needsConfirmation())main.postDelayed(confirmStill,600);
            }catch(RuntimeException e){end("局面处理异常，已停止");}
        });
    }
    private void wipe(){if(pixels!=null){Arrays.fill(pixels,0);pixels=null;}}
    private void end(String text){
        if(closed)return;
        if(text!=null)Toast.makeText(this,text,Toast.LENGTH_LONG).show();
        dispose();stopSelf();
    }
    private void dispose(){
        if(closed)return;
        closed=true;reading=false;generation++;running=false;suspended=false;
        main.removeCallbacksAndMessages(null);
        try {
            if(coach!=null)release(coach::pause);
            if(engine instanceof AbstractEngineBridge bridge)release(bridge::shutdown);
            if(overlay!=null)release(overlay::close);
            if(registered)release(()->unregisterReceiver(lockReceiver));
            if(virtual!=null)release(virtual::release);
            if(projection!=null){
                release(()->projection.unregisterCallback(projectionEvents));
                release(projection::stop);
            }
        } finally {
            if(vision!=null){
                vision.removeCallbacksAndMessages(null);
                vision.post(()->{
                    try{if(reader!=null)release(reader::close);}
                    finally{wipe();template=null;worker.quitSafely();}
                });
            }
            stopForeground(STOP_FOREGROUND_REMOVE);
        }
    }
    private static void release(Runnable operation){
        try{operation.run();}catch(RuntimeException e){
            android.util.Log.w("ScreenGuide","Resource already unavailable: "+e.getClass().getSimpleName());
        }
    }
    @Override public void onDestroy(){dispose();super.onDestroy();}
}
