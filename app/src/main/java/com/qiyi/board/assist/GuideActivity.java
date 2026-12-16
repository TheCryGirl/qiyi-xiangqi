package com.qiyi.board.assist;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import com.qiyi.board.R;
import com.qiyi.board.view.OptionRow;
import com.qiyi.board.view.Studio;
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
    private Studio ui;
    private SharedPreferences prefs;
    private TextView status;
    private CheckBox consent;
    private Button start,stop;
    private OptionRow calibrate,profileButton,policyButton,budget;
    private LinearLayout setup;
    private int side,turn=-1,policy=1,profile;
    private boolean requesting,learning,painted;
    private TemplateBoard learned;
    private Point sampleSize;
    private final Runnable poll=new Runnable(){
        @Override public void run(){update();status.postDelayed(this,1000);}
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);Studio.noWindowAnimations(this);setContentView(R.layout.activity_guide);
        ui=new Studio(this);
        prefs=getSharedPreferences("studio",MODE_PRIVATE);
        profile=clamp(prefs.getInt("profile",0),0,1);
        side=clamp(prefs.getInt("side",0),0,2);
        policy=clamp(prefs.getInt("policy",1),0,2);
        status=findViewById(R.id.guide_status);consent=findViewById(R.id.guide_consent);
        consent.setSaveEnabled(false);
        start=findViewById(R.id.guide_start);stop=findViewById(R.id.guide_stop);
        calibrate=findViewById(R.id.guide_calibrate);
        profileButton=findViewById(R.id.guide_profile);policyButton=findViewById(R.id.guide_policy);
        budget=findViewById(R.id.guide_budget);setup=findViewById(R.id.guide_setup);
        ui.attach((LinearLayout)findViewById(R.id.guide_root),1,getString(R.string.guide_title),()->explain(false));
        profileButton.setOnClickListener(v->choose(R.string.guide_page_profile_title,new String[]{getString(R.string.guide_auto),getString(R.string.guide_learn)},profile,i->{
            profile=i;learned=null;prefs.edit().putInt("profile",i).apply();
        }));
        policyButton.setOnClickListener(v->choose(R.string.guide_page_policy_title,choices(R.array.guide_policies),policy,i->{
            policy=i;prefs.edit().putInt("policy",i).apply();
        }));
        budget.setOnClickListener(v->ui.chooseGuideBudget(this::paint));
        calibrate.setOnClickListener(v->{
            try {photo.launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true));}
            catch(RuntimeException e){message(R.string.guide_page_no_picker);}
        });
        findViewById(R.id.guide_more).setOnClickListener(v->explain(true));
        start.setOnClickListener(v->begin());
        stop.setOnClickListener(v->{
            stopService(new Intent(this,GuideService.class));consent.setChecked(false);paint();update();
        });
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){ui.open(0);}
        });
        paint();update();
        int direction=getIntent().getIntExtra(Studio.DIRECTION,0);
        if(direction!=0)ui.animateContentIn(direction);
    }
    private int clamp(int value,int min,int max){return Math.max(min,Math.min(max,value));}
    private String[] choices(int id){return getResources().getStringArray(id);}
    private void paint(){
        LinearLayout root=findViewById(R.id.guide_root);
        root.setBackgroundColor(ui.paper);
        ui.label(status,false);status.setTextColor(0xFFF4EFE4);
        View hero=findViewById(R.id.guide_hero);
        hero.setBackground(ui.shape(0xff184f43,20));hero.setClipToOutline(true);
        styleLine(R.id.guide_side_title,0);
        styleLine(R.id.guide_turn_title,0);
        styleLine(R.id.guide_turn_hint,2);
        styleLine(R.id.guide_options_title,0);
        styleLine(R.id.guide_risk,2);
        TextView risk=findViewById(R.id.guide_risk);
        risk.setCompoundDrawables(ui.icon(R.drawable.studio_ic_shield,ui.jade,19),null,null,null);
        risk.setCompoundDrawablePadding(ui.dp(8));
        styleLine(R.id.guide_more,3);
        styleLine(R.id.guide_help,2);
        ui.card(findViewById(R.id.guide_options));
        rule(R.id.guide_rule_profile);rule(R.id.guide_rule_policy);rule(R.id.guide_rule_budget);
        ui.row(profileButton,getString(R.string.guide_page_board),profile==0?getString(R.string.guide_page_auto):getString(R.string.guide_page_learn),"target");
        ui.row(policyButton,getString(R.string.guide_page_loop),loopName(),"loop");
        ui.row(budget,getString(R.string.guide_page_think),ui.guideBudget(),"clock");
        ui.row(calibrate,"校准开局",learned==null?"选择截图":(learned.blackBottom()?"已校准 · 黑方在下":"已校准 · 红方在下"),"target");
        ui.segments((LinearLayout)findViewById(R.id.guide_side),new String[]{choices(R.array.guide_sides)[0],getString(R.string.guide_page_red_dot),getString(R.string.guide_page_black_dot)},side,i->{
            side=i;prefs.edit().putInt("side",i).apply();
        });
        ui.segments((LinearLayout)findViewById(R.id.guide_turn),new String[]{getString(R.string.guide_page_red_move),getString(R.string.guide_page_black_move)},turn,i->turn=i);
        consent.setTextColor(ui.ink);consent.setButtonTintList(android.content.res.ColorStateList.valueOf(ui.accent));
        ((TextView)findViewById(R.id.guide_more)).setTextColor(ui.jade);
        ui.primary(start);ui.secondary(stop);
        boolean template=profile==1;
        findViewById(R.id.guide_rule_profile).setVisibility(template?View.VISIBLE:View.GONE);
        calibrate.setVisibility(template?View.VISIBLE:View.GONE);
        findViewById(R.id.guide_help).setVisibility(template?View.VISIBLE:View.GONE);
        if(template)((TextView)findViewById(R.id.guide_help)).setText(R.string.guide_help);
        painted=true;
    }
    private void styleLine(int id,int kind){
        TextView view=findViewById(id);
        view.setTextColor(kind==0||kind==3?ui.ink:ui.muted);
        view.setTypeface(kind==0?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        if(kind==3)view.getPaint().setUnderlineText(true);
    }
    private void rule(int id){findViewById(id).setBackgroundColor(ui.divider);}
    private String loopName(){
        return getString(policy==0?R.string.guide_page_loop_0:policy==2?R.string.guide_page_loop_2:R.string.guide_page_loop_1);
    }
    private void choose(int title,String[] values,int selection,java.util.function.IntConsumer apply){
        Studio.prompt(this).setTitle(title).setSingleChoiceItems(values,selection,(d,i)->{
            apply.accept(i);paint();d.dismiss();
        }).setNegativeButton(R.string.guide_page_cancel,null).show();
    }
    private void explain(boolean full){
        ui.dialog(getString(full?R.string.guide_page_notice_title:R.string.guide_title),
                getString(R.string.guide_modes)+"\n\n"+getString(R.string.guide_capture_info)+"\n\n"+getString(R.string.guide_rules)+"\n\n"+getString(R.string.guide_wait));
    }
    private void update(){
        boolean active=GuideService.running;
        if(active)status.setText(GuideService.suspended?R.string.guide_page_hold:R.string.guide_page_live);
        else status.setText(R.string.guide_page_idle);
        boolean locked=active||requesting||learning;
        start.setVisibility(active?View.GONE:View.VISIBLE);
        stop.setVisibility(active?View.VISIBLE:View.GONE);
        setup.setVisibility(active?View.GONE:View.VISIBLE);
        for(View view:new View[]{findViewById(R.id.guide_turn),findViewById(R.id.guide_side),policyButton,profileButton,calibrate,budget,consent}){
            view.setEnabled(!locked);
            if(view instanceof LinearLayout group)for(int i=0;i<group.getChildCount();i++)group.getChildAt(i).setEnabled(!locked);
        }
        stop.setEnabled(active);
        String label=getString(Settings.canDrawOverlays(this)?R.string.guide_start:R.string.guide_grant);
        if(!label.contentEquals(start.getText())){start.setText(label);ui.primary(start);}
    }
    private void message(int text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    private void selected(androidx.activity.result.ActivityResult result){
        if(result.getResultCode()!=Activity.RESULT_OK || result.getData()==null)return;
        Uri uri=result.getData().getData();learning=true;learned=null;paint();update();
        io.execute(()->{
            try {
                Bitmap source=PhotoLoader.load(getContentResolver(),uri);
                runOnUiThread(()->{if(!isDestroyed()&&!isFinishing()){learning=false;update();align(source);}});
            } catch(Exception e){runOnUiThread(()->{if(!isDestroyed()){learning=false;update();message(R.string.guide_page_bad_photo);}});}
        });
    }
    private void align(Bitmap image){
        Point size=GuideService.screen(this);
        if(Math.abs(image.getWidth()*(double)size.y/image.getHeight()/size.x-1)>.015){message(R.string.guide_page_bad_ratio);return;}
        CalibrationView view=new CalibrationView(this,image);
        int h=Math.max(180,Math.round(getWindow().getDecorView().getHeight()*.54f));
        FrameLayout body=new FrameLayout(this);body.addView(view,-1,h);
        Studio.prompt(this).setTitle(R.string.guide_page_align).setView(body)
                .setNegativeButton(R.string.guide_page_cancel,null)
                .setNeutralButton(R.string.guide_page_black,(d,w)->learn(image,view.corners(),size,true))
                .setPositiveButton(R.string.guide_page_red,(d,w)->learn(image,view.corners(),size,false)).show();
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
                runOnUiThread(()->{if(!isDestroyed()){learned=template;sampleSize=size;learning=false;paint();update();message(R.string.guide_page_ready);}});
            }catch(RuntimeException|OutOfMemoryError ex){runOnUiThread(()->{if(!isDestroyed()){learning=false;update();message(R.string.guide_page_bad_template);}});}
        });
    }
    private void begin(){
        if(GuideService.running||requesting||learning)return;
        if(!Settings.canDrawOverlays(this)){
            try {startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));}
            catch(RuntimeException e){message(R.string.guide_page_overlay_settings);}
            message(R.string.guide_page_overlay);return;
        }
        if(turn<0){message(R.string.guide_page_pick_turn);return;}
        if(profile==1 && (learned==null || !GuideService.screen(this).equals(sampleSize))){message(R.string.guide_page_need_template);return;}
        if(!consent.isChecked()){message(R.string.guide_page_pick_ack);return;}
        requesting=true;update();
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS);return;
        }
        notificationResult(true);
    }
    private void notificationResult(boolean allowed){
        if(!requesting)return;
        if(!allowed || !getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()){
            requesting=false;update();message(R.string.guide_page_need_notice);return;
        }
        try {
            MediaProjectionManager mgr=getSystemService(MediaProjectionManager.class);
            Intent prompt=Build.VERSION.SDK_INT>=34?mgr.createScreenCaptureIntent(
                    android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay()):mgr.createScreenCaptureIntent();
            capture.launch(prompt);
        }catch(RuntimeException e){requesting=false;update();message(R.string.guide_page_no_capture);}
    }
    private void granted(androidx.activity.result.ActivityResult result){
        boolean valid=requesting && consent.isChecked() && !GuideService.running;
        requesting=false;consent.setChecked(false);update();
        if(!valid || result.getResultCode()!=RESULT_OK || result.getData()==null){message(R.string.guide_page_denied);return;}
        if(profile==1 && !GuideService.screen(this).equals(sampleSize)){message(R.string.guide_page_resized);return;}
        try {
            GuideService.start(this,result.getData(),side,turn,policy,profile==1?learned:null);
            learned=null;turn=-1;paint();status.setText(R.string.guide_page_live);
        }catch(RuntimeException e){message(R.string.guide_page_failed);}
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(!intent.hasExtra(Studio.TAB)){turn=-1;consent.setChecked(false);}
        paint();update();
        int direction=intent.getIntExtra(Studio.DIRECTION,0);
        if(direction!=0)ui.animateContentIn(direction);
    }
    @Override protected void onResume(){
        super.onResume();
        if(painted && Studio.dark(this)!=ui.dark)ui.refreshTheme();
        paint();poll.run();
    }
    @Override protected void onPause(){status.removeCallbacks(poll);super.onPause();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
}
