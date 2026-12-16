package com.qiyi.board.view;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.os.Build;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.*;
import com.qiyi.board.MainActivity;
import com.qiyi.board.PracticeActivity;
import com.qiyi.board.R;
import com.qiyi.board.assist.GuideActivity;
import com.qiyi.board.model.Fen;
import com.qiyi.board.settings.SearchSettings;
import com.qiyi.board.settings.SearchSettingsStore;
import com.qiyi.board.settings.StudioPreferences;
import java.util.function.IntConsumer;
import static android.view.ViewGroup.LayoutParams.*;

/** Shared visual shell. Activities own their sessions; a tab never owns a second board. */
public final class Studio {
    public static final String TAB="com.qiyi.board.tab";
    public static final String DIRECTION="com.qiyi.board.direction";
    private final Activity host;
    private LinearLayout root,header,nav;
    private TextView heading,helpButton;
    private int current;
    public int ink,muted,accent,jade,surface,paper,soft,onAccent,divider;
    public boolean dark;
    private IntConsumer navigate;
    private boolean chromeHidden;
    private long lastOpenAt;
    private static final String[] LABELS={"棋盘","识屏","对练","设置"};
    private static final int[] ICONS={R.drawable.studio_ic_board,R.drawable.studio_ic_scan,
            R.drawable.studio_ic_knight,R.drawable.studio_ic_settings};
    public Studio(Activity host){this.host=host;refreshTheme();}
    public static SharedPreferences prefs(Context c){return c.getSharedPreferences("studio",Context.MODE_PRIVATE);}
    public static AlertDialog.Builder prompt(Context c){
        return new AlertDialog.Builder(c,dark(c)?R.style.StudioNightDialog:R.style.StudioDayDialog);
    }
    public static boolean dark(Context c){
        String name=StudioPreferences.themeFile(c.getPackageName(),MainActivity.class.getName());
        return c.getSharedPreferences(name,Context.MODE_PRIVATE).getBoolean("dark",false);
    }
    public static String position(Context c){String fen=new SearchSettingsStore(c).xiangqiFen();return fen==null?Fen.initialFen():fen;}
    public static boolean flipped(Context c){return prefs(c).getBoolean("mainFlip",false);}
    public int dp(int n){return Math.round(n*host.getResources().getDisplayMetrics().density);}
    public GradientDrawable shape(int fill,int radius){
        GradientDrawable d=new GradientDrawable(); d.setColor(fill);d.setCornerRadius(dp(radius));return d;
    }
    private Drawable tap(int color,int r){return new RippleDrawable(ColorStateList.valueOf(dark?0x22ffffff:0x16000000),shape(color,r),null);}
    public Drawable icon(int resource,int color,int size){
        Drawable d=androidx.appcompat.content.res.AppCompatResources.getDrawable(host,resource).mutate();
        d.setTint(color);d.setBounds(0,0,dp(size),dp(size));return d;
    }
    public void attach(LinearLayout root,int tab,String title,Runnable help){
        this.root=root;current=tab;this.navigate=this::open;
        root.setOrientation(LinearLayout.VERTICAL);
        header=new LinearLayout(host);header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(19),dp(8),dp(14),dp(8));header.setMinimumHeight(dp(70));
        ImageView seal=new ImageView(host);seal.setImageResource(R.drawable.studio_seal);header.addView(seal,dp(32),dp(32));
        heading=new TextView(host);heading.setTextSize(24);heading.setTypeface(Typeface.SERIF,Typeface.BOLD);
        heading.setPadding(dp(10),0,0,0);heading.setText(title);heading.setAccessibilityHeading(true);
        header.addView(heading,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        helpButton=new TextView(host);helpButton.setGravity(Gravity.CENTER);helpButton.setTextSize(20);
        helpButton.setContentDescription("使用帮助");helpButton.setVisibility(help==null?View.GONE:View.VISIBLE);
        helpButton.setOnClickListener(v->{if(help!=null)help.run();});header.addView(helpButton,dp(48),dp(48));
        root.addView(header,0,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        nav=new LinearLayout(host);nav.setOrientation(LinearLayout.HORIZONTAL);nav.setBaselineAligned(false);
        nav.setPadding(0,dp(5),0,dp(5));nav.setElevation(dp(4));root.addView(nav,MATCH_PARENT,WRAP_CONTENT);
        WindowCompat.setDecorFitsSystemWindows(host.getWindow(),false);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            var b=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            int margin=Math.max(0,(v.getWidth()-dp(660)-b.left-b.right)/2);
            if(tab==0)margin=0;
            v.setPadding(b.left+margin,b.top,b.right+margin,b.bottom);return insets;
        });
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)ViewCompat.requestApplyInsets(v);});
        refreshTheme();
    }
    public void boardTabs(IntConsumer switcher, Button practice){
        navigate=switcher;
        ((ViewGroup)practice.getParent()).removeView(practice);
        boardPractice=practice;buildNav();
    }
    private Button boardPractice;
    public void showTab(int tab){
        current=tab;header.setVisibility(chromeHidden||tab==0?View.GONE:View.VISIBLE);
        nav.setVisibility(chromeHidden?View.GONE:View.VISIBLE);
        heading.setText(LABELS[tab]);buildNav();
    }
    public void open(int tab){
        if(tab<0||tab>3||tab==current)return;
        long now=android.os.SystemClock.uptimeMillis();
        if(now-lastOpenAt<250)return;
        lastOpenAt=now;
        Class<?> target=tab==1?GuideActivity.class:tab==2?PracticeActivity.class:MainActivity.class;
        Intent next=new Intent(host,target).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_NO_ANIMATION);
        next.putExtra(TAB,tab);
        next.putExtra(DIRECTION,tab>current?1:-1);
        host.startActivity(next);
        host.overridePendingTransition(0,0);
    }
    /** The window chrome stays put; only the page content eases in from the tab direction. */
    public void animateContentIn(int direction){
        if(root==null||!ValueAnimator.areAnimatorsEnabled())return;
        int offset=dp(18)*(direction<0?-1:1);
        for(int i=0;i<root.getChildCount();i++){
            View child=root.getChildAt(i);
            if(child==header||child==nav||child.getVisibility()!=View.VISIBLE)continue;
            child.animate().cancel();
            child.setTranslationX(offset);
            child.setAlpha(0.72f);
            child.animate().translationX(0f).alpha(1f).setDuration(240)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
    }
    /** Hide the shared header and tab bar without touching page state or engines. */
    public void setFullscreen(boolean hidden){
        chromeHidden=hidden;
        if(nav==null)return;
        nav.setVisibility(hidden?View.GONE:View.VISIBLE);
        header.setVisibility(hidden||current==0?View.GONE:View.VISIBLE);
    }
    public static void hideSystemBars(Activity host,boolean hidden){
        WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(host.getWindow(),host.getWindow().getDecorView());
        if(hidden){
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        }else bars.show(WindowInsetsCompat.Type.systemBars());
    }
    /** API 34+ replacement for overridePendingTransition: 0 means no window animation. */
    public static void noWindowAnimations(Activity host){
        if(Build.VERSION.SDK_INT>=34){
            host.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,0,0);
            host.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,0,0);
        }
    }
    private void buildNav(){
        nav.removeAllViews();
        for(int i=0;i<LABELS.length;i++){
            final int tab=i;boolean on=i==current;int color=on?accent:muted;
            Button b=i==2 && boardPractice!=null?boardPractice:new androidx.appcompat.widget.AppCompatButton(host,null,0);
            b.setText(LABELS[i]);b.setTextSize(12);b.setAllCaps(false);b.setTextColor(color);b.setSelected(on);
            b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(54));b.setGravity(Gravity.CENTER);b.setPadding(0,dp(2),0,dp(2));
            b.setTypeface(Typeface.DEFAULT,on?Typeface.BOLD:Typeface.NORMAL);b.setIncludeFontPadding(false);
            b.setBackgroundTintList(null);b.setBackground(tap(0,18));b.setCompoundDrawablePadding(dp(4));
            Drawable image=icon(ICONS[i],color,22);
            LayerDrawable glyph=new LayerDrawable(new Drawable[]{shape(on?soft:0,15),image});
            glyph.setLayerGravity(1,Gravity.CENTER);glyph.setLayerSize(1,dp(22),dp(22));glyph.setBounds(0,0,dp(52),dp(28));
            b.setCompoundDrawables(null,glyph,null,null);
            b.setOnClickListener(v->{if(tab!=current)navigate.accept(tab);});
            nav.addView(b,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        }
    }
    public void refreshTheme(){
        dark=dark(host);ink=host.getColor(dark?R.color.night_ink:R.color.day_ink);
        surface=host.getColor(dark?R.color.night_card:R.color.day_card);
        paper=host.getColor(dark?R.color.night_table:R.color.day_table);
        soft=host.getColor(dark?R.color.night_soft:R.color.day_soft);
        accent=host.getColor(dark?R.color.night_accent:R.color.day_accent);
        muted=host.getColor(dark?R.color.night_muted:R.color.day_muted);
        jade=dark?0xff95dfc3:0xff184f43;onAccent=dark?paper:surface;divider=dark?0xff354a41:0xffe7e7de;
        if(root==null)return;
        root.setBackgroundColor(paper);heading.setTextColor(ink);
        header.setBackground(peaks());
        helpButton.setBackground(tap(surface,24));helpButton.setCompoundDrawables(icon(R.drawable.studio_ic_help,ink,21),null,null,null);
        helpButton.setPadding(dp(13),0,0,0);
        nav.setBackgroundColor(surface);buildNav();
        var bars=WindowCompat.getInsetsController(host.getWindow(),root);
        bars.setAppearanceLightStatusBars(!dark);bars.setAppearanceLightNavigationBars(!dark);
        if(Build.VERSION.SDK_INT<35){host.getWindow().setStatusBarColor(paper);host.getWindow().setNavigationBarColor(surface);}
    }
    public Drawable peaks(){
        Drawable image=androidx.appcompat.content.res.AppCompatResources.getDrawable(host,
                dark?R.drawable.studio_peaks_dark:R.drawable.studio_peaks).mutate();
        return new LayerDrawable(new Drawable[]{image}){
            @Override public int getMinimumWidth(){return 0;}
            @Override public int getMinimumHeight(){return 0;}
        };
    }
    public void label(TextView t,boolean strong){
        t.setTextColor(strong?ink:muted);t.setTypeface(Typeface.DEFAULT,strong?Typeface.BOLD:Typeface.NORMAL);
    }
    public void card(View v){
        GradientDrawable d=shape(surface,18);d.setStroke(Math.max(1,dp(1)),divider);v.setBackground(d);
        v.setClipToOutline(true);v.setElevation(dp(1));
    }
    public void primary(Button b){action(b,accent,onAccent);}
    public void secondary(Button b){action(b,dark?0xff274439:0xffe2eee7,jade);}
    private void action(Button b,int fill,int color){
        b.setBackgroundTintList(null);b.setStateListAnimator(null);b.setBackground(tap(fill,15));
        b.setTextColor(color);b.setMinHeight(dp(54));b.setMinimumHeight(dp(54));b.setTextSize(17);b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);b.setGravity(Gravity.CENTER);b.setPadding(dp(8),dp(9),dp(8),dp(9));
        int id=b.getId();int icon=id==R.id.setup_start?R.drawable.studio_ic_play:id==R.id.guide_start?R.drawable.studio_ic_scan:
                id==R.id.btn_follow?R.drawable.studio_ic_loop:id==R.id.btn_analyze?R.drawable.studio_ic_analysis:0;
        if(icon!=0 && (id==R.id.guide_start || id==R.id.setup_start || (host.getResources().getConfiguration().screenWidthDp>=390
                && host.getResources().getConfiguration().fontScale<=1.1f))){
            b.setCompoundDrawables(icon(icon,color,19),null,null,null);
            b.setCompoundDrawablePadding(dp(5));
            b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            b.post(()->centerAction(b));
            if(b.getTag(R.id.studio_row_hook)==null){
                b.setTag(R.id.studio_row_hook,true);
                b.addOnLayoutChangeListener((v,l,t,r,bt,ol,ot,or,ob)->{if(r-l!=or-ol)centerAction(b);});
            }
        }else b.setCompoundDrawables(null,null,null,null);
    }
    private void centerAction(Button b){
        if(b.getWidth()==0 || b.getCompoundDrawables()[0]==null)return;
        int pad=Math.max(dp(5),(b.getWidth()-dp(24)-Math.round(b.getPaint().measureText(b.getText().toString())))/2);
        b.setPadding(pad,dp(9),dp(5),dp(9));
    }
    public void segments(LinearLayout group,String[] labels,int selected,IntConsumer onSelect){
        group.removeAllViews();group.setOrientation(LinearLayout.HORIZONTAL);group.setBaselineAligned(false);
        group.setBackground(shape(dark?0xff101d19:0xffe6e8e1,15));group.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<labels.length;i++){
            final int index=i;
            TextView b=new TextView(host);b.setGravity(Gravity.CENTER);b.setTextSize(15);b.setMinHeight(dp(48));
            b.setPadding(dp(3),dp(4),dp(3),dp(4));b.setText(labels[i]);
            group.addView(b,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
            b.setOnClickListener(v->{if(!group.isEnabled())return;selectSegment(group,index);onSelect.accept(index);});
        }
        selectSegment(group,selected);
    }
    private void selectSegment(LinearLayout group,int selected){
        for(int i=0;i<group.getChildCount();i++){
            TextView v=(TextView)group.getChildAt(i);boolean on=i==selected;
            String text=v.getText().toString();v.setSelected(on);v.setElevation(on?dp(1):0);
            v.setBackground(tap(on?surface:0,12));v.setTypeface(Typeface.DEFAULT,on?Typeface.BOLD:Typeface.NORMAL);
            v.setTextColor(on?(text.contains("红")?accent:jade):muted);
            if(text.startsWith("●")){
                SpannableString colored=new SpannableString(text);
                colored.setSpan(new ForegroundColorSpan(text.contains("红")?accent:ink),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                v.setText(colored);
            }
        }
    }
    public int glyph(String name){return switch(name){
        case "play"->R.drawable.studio_ic_play; case "book"->R.drawable.studio_ic_book;
        case "setup"->R.drawable.studio_ic_setup;
        case "chip"->R.drawable.studio_ic_chip; case "layers"->R.drawable.studio_ic_layers;
        case "sliders"->R.drawable.studio_ic_sliders;case "scan"->R.drawable.studio_ic_scan;
        case "arrow"->R.drawable.studio_ic_arrow;case "moon"->R.drawable.studio_ic_moon;
        case "folder"->R.drawable.studio_ic_folder;case "help"->R.drawable.studio_ic_help;
        case "info"->R.drawable.studio_ic_info;case "target"->R.drawable.studio_ic_target;
        case "photo"->R.drawable.studio_ic_photo;case "clock"->R.drawable.studio_ic_clock;
        case "loop"->R.drawable.studio_ic_loop;default->R.drawable.studio_ic_board;};}
    /** Icon, title, value and chevron are independent views; binding never rebuilds a button. */
    public void row(OptionRow row,String title,String value,String symbol){
        row.setBackground(tap(0,12));
        row.setRow(this,title,value,symbol);
    }
    public void dialog(String title,String message){
        prompt(host).setTitle(title).setMessage(message).setPositiveButton("知道了",null).show();
    }
    public static SearchSettings guideSettings(Context c){
        return StudioPreferences.budget(new SearchSettingsStore(c).load(),prefs(c).getInt("guideMs",0));
    }
    public static String budget(SearchSettings s){
        return StudioPreferences.label(s);
    }
    public String guideBudget(){return budget(guideSettings(host));}
    public void chooseGuideBudget(Runnable refresh){
        int[] ms={0,1000,3000,5000,10000};int current=prefs(host).getInt("guideMs",0),selected=0;
        for(int i=0;i<ms.length;i++)if(ms[i]==current)selected=i;
        prompt(host).setTitle("识屏每步思考").setSingleChoiceItems(new String[]{"沿用棋盘设置","1 秒","3 秒","5 秒","10 秒"},selected,(d,i)->{
            prefs(host).edit().putInt("guideMs",ms[i]).apply();d.dismiss();refresh.run();
        }).setNegativeButton("取消",null).show();
    }
}
