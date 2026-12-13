package com.qiyi.board.view;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.qiyi.board.R;

/** Local overlay: no WindowManager overlay or permission outside this Activity. */
public final class PracticePanel {
    private final View panel;
    private final FrameLayout root;
    private final View scroll;
    private float startX, startY, oldX, oldY;
    private boolean dragged;
    private final float scale;
    private int opacity;

    public PracticePanel(Activity host, boolean dark) {
        root=host.findViewById(R.id.practice_root);
        scroll=host.findViewById(R.id.practice_scroll);
        panel=host.findViewById(R.id.controller);
        scale=host.getResources().getDisplayMetrics().density;
        int surface=host.getColor(dark?R.color.night_card:R.color.day_card);
        int table=host.getColor(dark?R.color.night_table:R.color.day_table);
        int ink=host.getColor(dark?R.color.night_ink:R.color.day_ink);
        int accent=host.getColor(dark?R.color.night_accent:R.color.day_accent);
        int soft=host.getColor(dark?R.color.night_soft:R.color.day_soft);
        root.setBackgroundColor(table);
        WindowCompat.setDecorFitsSystemWindows(host.getWindow(),false);
        var bars=WindowCompat.getInsetsController(host.getWindow(),root);
        bars.setAppearanceLightStatusBars(!dark);bars.setAppearanceLightNavigationBars(!dark);
        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            var p=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            view.setPadding(p.left+dp(10),p.top+dp(6),p.right+dp(10),p.bottom+dp(8));return insets;
        });
        for(int id:new int[]{R.id.back,R.id.standard,R.id.photo,R.id.flip,R.id.undo,R.id.settings,R.id.analyze,
                R.id.play_one,R.id.record,R.id.start,R.id.pause,R.id.stop,R.id.collapse,R.id.handle}) {
            Button b=host.findViewById(id);
            boolean primary=id==R.id.start||id==R.id.photo,stop=id==R.id.stop;
            b.setBackgroundTintList(null);
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30000000),
                    shape(stop?0xff902d22:primary?accent:soft,12),null));
            b.setTextColor(stop?0xffffffff:primary?(dark?table:surface):accent);
        }
        for(int id:new int[]{R.id.status,R.id.options,R.id.turn,R.id.privacy,R.id.practice_title,R.id.line_detail}) {
            TextView t=host.findViewById(id); t.setTextColor(id==R.id.turn||id==R.id.status?accent:ink);
        }
        host.findViewById(R.id.report_card).setBackground(shape(surface,18));
        panel.setBackground(shape(surface,18));
        panel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int bottom=v.getHeight()+dp(12);
            if(scroll.getPaddingBottom()!=bottom)scroll.setPadding(0,0,0,bottom);
            clamp();
        });
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int max=Math.min(dp(420),r-l-v.getPaddingLeft()-v.getPaddingRight());
            if(max>0 && panel.getLayoutParams().width!=max) {
                panel.getLayoutParams().width=max; panel.requestLayout();
            }
            View board=host.findViewById(R.id.practice_board);
            int boardWidth=Math.min(dp(490),r-l-v.getPaddingLeft()-v.getPaddingRight());
            if(boardWidth>0 && board.getLayoutParams().width!=boardWidth) {
                board.getLayoutParams().width=boardWidth;board.getLayoutParams().height=Math.round(boardWidth*1.16f);board.requestLayout();
            }
            clamp();
        });
        Button collapse=host.findViewById(R.id.collapse);
        View actions=host.findViewById(R.id.run_actions);
        collapse.setOnClickListener(v->{
            boolean hide=actions.getVisibility()==View.VISIBLE;
            actions.setVisibility(hide?View.GONE:View.VISIBLE);
            collapse.setText(hide?R.string.practice_expand:R.string.practice_collapse);
        });
        View handle=host.findViewById(R.id.handle);
        handle.setOnClickListener(v->{opacity=(opacity+1)%3;panel.setAlpha(1f-opacity*.15f);});
        handle.setOnTouchListener((v,e)->{
            switch(e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX=e.getRawX();startY=e.getRawY();oldX=panel.getX();oldY=panel.getY();dragged=false;return true;
                case MotionEvent.ACTION_MOVE:
                    float dx=e.getRawX()-startX,dy=e.getRawY()-startY;
                    if(Math.abs(dx)+Math.abs(dy)>dp(5))dragged=true;
                    if(dragged){panel.setX(oldX+dx);panel.setY(oldY+dy);clamp();}return true;
                case MotionEvent.ACTION_UP: if(!dragged)v.performClick();return true;
                case MotionEvent.ACTION_CANCEL: return true;
                default: return false;
            }
        });
    }
    private int dp(int n){return Math.round(n*scale);}
    private GradientDrawable shape(int color,int radius) {
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    private void clamp() {
        panel.setX(Math.max(root.getPaddingLeft(),Math.min(panel.getX(),root.getWidth()-root.getPaddingRight()-panel.getWidth())));
        panel.setY(Math.max(root.getPaddingTop(),Math.min(panel.getY(),root.getHeight()-root.getPaddingBottom()-panel.getHeight())));
    }
}
