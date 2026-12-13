package com.qiyi.board.assist;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.qiyi.board.R;
import com.qiyi.board.vision.CalibrationView;
import com.qiyi.board.vision.PhotoLoader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Every projection starts here with an explicit confirmation and a fresh system token. */
public final class GuideActivity extends AppCompatActivity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<Intent> capture=registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),this::granted);
    private final ActivityResultLauncher<Intent> photo=registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),this::selected);
    private final ActivityResultLauncher<String> notifications=registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),this::notificationResult);
    private TextView status;
    private CheckBox consent;
    private Button start,calibrate;
    private int side,turn=-1,policy=1,profile;
    private boolean requesting,learning;
    private TemplateBoard learned;
    private Point sampleSize;
    private final Runnable poll=new Runnable(){
        @Override public void run(){update();status.postDelayed(this,1000);}
    };
    private boolean wasRunning;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);setContentView(R.layout.activity_guide);
        View root=findViewById(R.id.guide_root);root.setBackgroundColor(getColor(R.color.day_table));
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        var bars=WindowCompat.getInsetsController(getWindow(),root);
        bars.setAppearanceLightStatusBars(true);bars.setAppearanceLightNavigationBars(true);
        int pad=Math.round(getResources().getDisplayMetrics().density*14);
        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            var p=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            view.setPadding(p.left+pad,p.top+pad/2,p.right+pad,p.bottom+pad/2);return insets;
        });
        status=findViewById(R.id.guide_status);consent=findViewById(R.id.guide_consent);
        consent.setSaveEnabled(false);
        start=findViewById(R.id.guide_start);calibrate=findViewById(R.id.guide_calibrate);
        findViewById(R.id.guide_back).setOnClickListener(v->finish());
        findViewById(R.id.guide_stop).setOnClickListener(v->{
            stopService(new Intent(this,GuideService.class));consent.setChecked(false);status.setText(R.string.guide_ready);
        });
        findViewById(R.id.guide_profile).setOnClickListener(v->choose("选择棋盘样式",new String[]{getString(R.string.guide_auto),getString(R.string.guide_learn)},profile,i->{profile=i;learned=null;}));
        findViewById(R.id.guide_turn).setOnClickListener(v->choose("当前行棋方",choices(R.array.guide_turns),turn,i->turn=i));
        findViewById(R.id.guide_side).setOnClickListener(v->choose("我的执方",choices(R.array.guide_sides),side,i->side=i));
        findViewById(R.id.guide_policy).setOnClickListener(v->choose("防循环",choices(R.array.guide_policies),policy,i->policy=i));
        calibrate.setOnClickListener(v->{
            try {photo.launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true));}
            catch(RuntimeException e){message("没有可用的图片选择器");}
        });
        start.setOnClickListener(v->begin());
        labels();update();
    }
    private String[] choices(int id){return getResources().getStringArray(id);}
    private void labels(){
        ((Button)findViewById(R.id.guide_profile)).setText(profile==0?R.string.guide_auto:R.string.guide_learn);
        ((Button)findViewById(R.id.guide_side)).setText(choices(R.array.guide_sides)[side]);
        ((Button)findViewById(R.id.guide_turn)).setText(turn<0?"选择行棋方":choices(R.array.guide_turns)[turn]);
        ((Button)findViewById(R.id.guide_policy)).setText(choices(R.array.guide_policies)[policy]);
        calibrate.setVisibility(profile==0?View.GONE:View.VISIBLE);
        findViewById(R.id.guide_help).setVisibility(profile==0?View.GONE:View.VISIBLE);
        calibrate.setText(learned==null?getString(R.string.guide_calibrate):getString(R.string.guide_calibrated,learned.blackBottom()?"黑方":"红方"));
    }
    private void choose(String title,String[] values,int selection,java.util.function.IntConsumer apply){
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(values,selection,(d,i)->{
            apply.accept(i);labels();d.dismiss();
        }).setNegativeButton("取消",null).show();
    }
    private void update(){
        boolean active=GuideService.running;
        if(active)status.setText(GuideService.suspended?R.string.guide_paused:R.string.guide_active);
        else if(wasRunning)status.setText(R.string.guide_ready);
        wasRunning=active;
        for(int id:new int[]{R.id.guide_start,R.id.guide_turn,R.id.guide_side,R.id.guide_policy,R.id.guide_profile,R.id.guide_calibrate,R.id.guide_consent})
            findViewById(id).setEnabled(!active && !requesting && !learning);
        findViewById(R.id.guide_stop).setEnabled(active);
        start.setText(Settings.canDrawOverlays(this)?R.string.guide_start:R.string.guide_grant);
    }
    private void message(String text){status.setText(text);Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    private void selected(androidx.activity.result.ActivityResult result){
        if(result.getResultCode()!=Activity.RESULT_OK || result.getData()==null)return;
        Uri uri=result.getData().getData();learning=true;learned=null;labels();update();
        io.execute(()->{
            try {
                Bitmap source=PhotoLoader.load(getContentResolver(),uri);
                runOnUiThread(()->{if(!isDestroyed()&&!isFinishing()){learning=false;update();align(source);}});
            } catch(Exception e){runOnUiThread(()->{if(!isDestroyed()){learning=false;update();message("无法载入，请选本地完整截图");}});}
        });
    }
    private void align(Bitmap image){
        Point size=GuideService.screen(this);
        if(Math.abs(image.getWidth()*(double)size.y/image.getHeight()/size.x-1)>.015){message("请用与当前屏幕比例一致的完整截图");return;}
        CalibrationView view=new CalibrationView(this,image);
        int h=Math.max(180,Math.round(getWindow().getDecorView().getHeight()*.54f));
        FrameLayout body=new FrameLayout(this);body.addView(view,-1,h);
        new AlertDialog.Builder(this).setTitle("对齐标准开局 · 选择下方颜色").setView(body)
                .setNegativeButton("取消",null)
                .setNeutralButton("黑方在下",(d,w)->learn(image,view.corners(),size,true))
                .setPositiveButton("红方在下",(d,w)->learn(image,view.corners(),size,false)).show();
    }
    private void learn(Bitmap image,float[] corners,Point size,boolean flipped){
        learning=true;update();
        io.execute(()->{
            try {
                Point frame=GuideService.resolution(size);
                Bitmap scaled=Bitmap.createScaledBitmap(image,frame.x,frame.y,true);
                int[] pixels=new int[frame.x*frame.y];scaled.getPixels(pixels,0,frame.x,0,0,frame.x,frame.y);
                float[] calibrated=FramePixels.scale(corners,image.getWidth(),image.getHeight(),frame.x,frame.y);
                TemplateBoard template=TemplateBoard.learn(pixels,frame.x,frame.y,calibrated,flipped);
                runOnUiThread(()->{if(!isDestroyed()){learned=template;sampleSize=size;learning=false;labels();update();message("模板已就绪。请保持相同布局和方向");}});
            }catch(RuntimeException|OutOfMemoryError ex){runOnUiThread(()->{if(!isDestroyed()){learning=false;update();message("模板无效，请重新选择标准开局并校准");}});}
        });
    }
    private void begin(){
        if(GuideService.running||requesting||learning)return;
        if(!Settings.canDrawOverlays(this)){
            try {startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));}
            catch(RuntimeException e){message("请在系统设置中允许棋弈象棋显示悬浮窗");}return;
        }
        if(turn<0){message("请先指定启动时的行棋方");return;}
        if(profile==1 && (learned==null || !GuideService.screen(this).equals(sampleSize))){message("请先选择标准开局截图并校准");return;}
        if(!consent.isChecked()){message("请阅读并确认练习场景和共享范围");return;}
        requesting=true;update();
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS);return;
        }
        notificationResult(true);
    }
    private void notificationResult(boolean allowed){
        if(!requesting)return;
        if(!allowed || !getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()){
            requesting=false;update();message("请允许通知，以便始终能从通知栏停止共享");return;
        }
        try {
            MediaProjectionManager mgr=getSystemService(MediaProjectionManager.class);
            Intent prompt=Build.VERSION.SDK_INT>=34?mgr.createScreenCaptureIntent(
                    android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay()):mgr.createScreenCaptureIntent();
            capture.launch(prompt);
        }catch(RuntimeException e){requesting=false;update();message("设备不支持系统屏幕共享");}
    }
    private void granted(androidx.activity.result.ActivityResult result){
        boolean valid=requesting && consent.isChecked() && !GuideService.running;
        requesting=false;consent.setChecked(false);update();
        if(!valid || result.getResultCode()!=RESULT_OK || result.getData()==null){message("未启动共享，请重新授权");return;}
        if(profile==1 && !GuideService.screen(this).equals(sampleSize)){message("屏幕已改变，请重新校准");return;}
        try {
            GuideService.start(this,result.getData(),side,turn,policy,profile==1?learned:null);
            learned=null;turn=-1;labels();wasRunning=true;status.setText(R.string.guide_active);
        }catch(RuntimeException e){message("共享启动失败，请检查权限");}
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        turn=-1;consent.setChecked(false);labels();update();
    }
    @Override protected void onResume(){super.onResume();poll.run();}
    @Override protected void onPause(){status.removeCallbacks(poll);super.onPause();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
}
