package com.qiyi.board.view;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.qiyi.board.R;
import com.qiyi.board.settings.SearchSettings;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;

/** A full-page settings index, keeping destructive actions off the top level. */
public final class StudioSettings {
    private final AppCompatActivity host;
    private final Studio ui;
    private final ScrollView scroll;
    private final LinearLayout content;
    private LinearLayout group;
    private final SharedPreferences prefs;
    private final Runnable changeTheme,advanced,records;
    private final Consumer<SearchSettings> commit;
    public StudioSettings(AppCompatActivity host,Studio ui,Runnable changeTheme,Runnable advanced,
                          Runnable records,Consumer<SearchSettings> commit){
        this.host=host;this.ui=ui;this.changeTheme=changeTheme;this.advanced=advanced;this.records=records;this.commit=commit;
        prefs=Studio.prefs(host);
        scroll=new ScrollView(host);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        content=new LinearLayout(host);content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        scroll.addOnLayoutChangeListener((v,l,t,r,b,a,c,d,e)->{
            int margin=Math.max(ui.dp(20),(r-l-ui.dp(565))/2);
            if(content.getPaddingLeft()!=margin)content.setPadding(margin,0,margin,ui.dp(22));
        });
    }
    public View view(){return scroll;}
    private void title(String label){
        TextView heading=new TextView(host);heading.setTextSize(17);heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setText(label);heading.setTextColor(ui.ink);heading.setAccessibilityHeading(true);
        heading.setPadding(ui.dp(2),ui.dp(content.getChildCount()==0?10:26),0,ui.dp(11));
        content.addView(heading,MATCH_PARENT,WRAP_CONTENT);
        group=new LinearLayout(host);group.setOrientation(LinearLayout.VERTICAL);ui.card(group);
        content.addView(group,MATCH_PARENT,WRAP_CONTENT);
    }
    private void row(String icon,String label,String value,Runnable tap){
        if(group.getChildCount()>0){
            View rule=new View(host);rule.setBackgroundColor(ui.divider);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH_PARENT,Math.max(1,ui.dp(1)));
            p.setMargins(ui.dp(49),0,ui.dp(14),0);group.addView(rule,p);
        }
        OptionRow row=new OptionRow(host);
        row.setOnClickListener(v->tap.run());ui.row(row,label,value,icon);
        group.addView(row,MATCH_PARENT,WRAP_CONTENT);
    }
    public void render(SearchSettings settings){
        int y=scroll.getScrollY();content.removeAllViews();
        title("引擎与分析");
        row("chip","分析引擎","Pikafish",()->ui.dialog("Pikafish","本地象棋引擎，使用 NNUE 评估。深度、候选和评分均来自实际搜索。\n\n分析时，分值以行棋方为准。主棋桌候选数独立设置，识屏和对练最多请求 5 条。"));
        row("clock",settings.mode()==SearchSettings.Mode.TIME?"默认思考时间":"默认搜索深度",Studio.budget(settings),()->{
            String[] opts={"1 秒","3 秒","5 秒","10 秒","自定义时间或深度"};
            int selected=-1;int[] times={1000,3000,5000,10000};
            for(int i=0;i<times.length;i++)if(settings.mode()==SearchSettings.Mode.TIME && settings.moveTimeMs()==times[i])selected=i;
            pick("每步思考",opts,selected,i->{if(i==4)advanced.run();else commit.accept(settings.copy().setMode(SearchSettings.Mode.TIME).setMoveTimeMs(times[i]));});
        });
        row("layers","棋盘候选数",settings.multiPv()+" 条",()->pick("棋盘候选数",new String[]{"1 条","2 条","3 条","4 条","5 条"},settings.multiPv()-1,i->commit.accept(settings.copy().setMultiPv(i+1))));
        row("sliders","高级参数","深度、线程、缓存",advanced);
        title("识屏与显示");
        row("scan","识屏与校准",prefs.getInt("profile",0)==0?"混合识别":"通用模板",()->ui.open(1));
        row("arrow","箭头与悬浮球","",this::displayOptions);
        row("moon","外观",ui.dark?"夜间":"日间",()->pick("外观",new String[]{"日间 · 宣纸白","夜间 · 松墨绿"},ui.dark?1:0,i->{if((i==1)!=ui.dark)changeTheme.run();}));
        title("棋谱与帮助");
        row("folder","棋谱与局面管理","",records);
        row("help","使用帮助","",()->ui.dialog("棋弈使用帮助","棋盘　点棋子，再点落点。摆棋用于编辑局面；棋谱可输入、复制或重放。\n\n识屏　先确认轮次和提示方，再授权共享。点悬浮球暂停或停止。请仅用于允许辅助的练习。\n\n对练　选执方和起点后开始。切换页面自动暂停，不改主棋盘。\n\n设置　默认时间和深度用于主棋桌。识屏和对练可单独设置，或选择沿用主棋桌。"));
        String version=host.getString(R.string.qiyi_version);
        row("info","关于棋弈",version,()->ui.dialog("棋弈象棋 "+version,"本地试用版 · Android 10 及以上\nPikafish / GPLv3\n\n棋谱回放使用副本，不改变当前棋局。棋谱与偏好保存在本机。识屏由系统逐次授权，暂停不会结束共享，用完请点停止。\n\n本软件非引擎官方产品，NNUE 权重再分发授权尚未确认。"));
        scroll.post(()->scroll.scrollTo(0,y));
    }
    private void pick(String title,String[] entries,int current,java.util.function.IntConsumer save){
        Studio.prompt(host).setTitle(title).setSingleChoiceItems(entries,current,(d,i)->{
            d.dismiss();save.accept(i);
        }).setNegativeButton("取消",null).show();
    }
    private void displayOptions(){
        String[] widths={"纤细","标准","加粗"};int width=Math.min(2,Math.max(0,prefs.getInt("stroke",1)));
        boolean right=prefs.getBoolean("badgeRight",false);
        Studio.prompt(host).setTitle("识屏样式 · 下次启动生效").setItems(new String[]{"箭头粗细　"+widths[width],"悬浮球初始位置　"+(right?"右上":"左上")},(d,i)->{
            if(i==0)pick("箭头粗细",widths,width,n->prefs.edit().putInt("stroke",n).apply());
            else pick("悬浮球初始位置",new String[]{"左上","右上"},right?1:0,n->prefs.edit().putBoolean("badgeRight",n==1).apply());
        }).setNegativeButton("关闭",null).show();
    }
}
