package com.qiyi.board.vision;

import android.graphics.Bitmap;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.qiyi.board.R;
import com.qiyi.board.model.Piece;
import com.qiyi.board.view.BoardView;
import com.qiyi.board.view.Studio;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** One local file at a time. Image data is released when the preview is dismissed. */
public final class PhotoReview {
    public interface Callback {
        void ready(String fen, boolean flipped);
        void status(String text);
    }
    private final AppCompatActivity host;
    private final ExecutorService io;
    private final Callback callback;
    private Future<?> task;
    private int generation;
    private AlertDialog dialog;
    private Bitmap image;

    public PhotoReview(AppCompatActivity host, ExecutorService io, Callback callback) {
        this.host=host; this.io=io; this.callback=callback;
    }
    public boolean busy() { return task != null || image != null; }
    public void cancel() {
        generation++;
        if(task!=null)task.cancel(true);
        task=null; image=null;
        if(dialog!=null) dialog.dismiss();
        dialog=null;
    }
    public void open(Uri uri) {cancel();scan(uri,null);}
    private boolean current(int id) {return id==generation && !host.isFinishing() && !host.isDestroyed();}
    private void scan(Uri uri, float[] corners) {
        int id=++generation;
        Bitmap existing=image;
        callback.status("正在本机识别棋盘…");
        task=io.submit(()->{
            try {
                Bitmap bitmap=existing==null?PhotoLoader.load(host.getContentResolver(),uri):existing;
                int w=bitmap.getWidth(),h=bitmap.getHeight();
                int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);
                BoardReader.Result result=BoardReader.read(pixels,w,h,corners);
                host.runOnUiThread(()->{
                    if(!current(id))return;
                    image=bitmap;
                    if(!result.located) calibrate(result.corners,"没有定位到完整棋盘，请校准");
                    else preview(result);
                });
            } catch(IOException | RuntimeException | OutOfMemoryError error) {
                host.runOnUiThread(()->{
                    if(!current(id))return;
                    if(existing!=null && error instanceof IllegalArgumentException) calibrate(corners,error.getMessage());
                    else {cancel();callback.status("无法识别，请换一张完整清晰的静态截图");}
                });
            }
        });
    }
    private int dp(int x){return Math.round(x*host.getResources().getDisplayMetrics().density);}
    private int availableHeight() {return Math.max(dp(150), Math.min(dp(570), Math.round(host.getWindow().getDecorView().getHeight()*.48f)));}
    private LinearLayout column() {
        LinearLayout l=new LinearLayout(host);l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(14),dp(8),dp(14),dp(8));l.setBackgroundColor(host.getColor(Studio.dark(host)?R.color.night_card:R.color.day_card));return l;
    }
    private TextView hint(LinearLayout l,String text) {
        TextView t=new TextView(host);t.setTextColor(host.getColor(Studio.dark(host)?R.color.night_ink:R.color.day_ink));t.setTextSize(14);
        t.setPadding(0,dp(5),0,dp(5));t.setText(text);l.addView(t);return t;
    }
    private ScrollView scroll(View child){ScrollView s=new ScrollView(host);s.addView(child);return s;}
    private void abandon() {cancel();callback.status("已取消导入，练习局面未变");}
    private void calibrate(float[] corners,String title) {
        if(image==null)return;
        LinearLayout body=column();
        hint(body,"点左上、右下交叉点的中心，或拖四角微调。网格应对齐棋盘线，不是外框。");
        CalibrationView grid=new CalibrationView(host,image);
        if(corners!=null)grid.setCorners(corners[0],corners[1],corners[2],corners[3]);
        body.addView(grid,-1,availableHeight());
        dialog=Studio.prompt(host).setTitle(title).setView(scroll(body))
                .setPositiveButton("重新识别",(d,w)->scan(null,grid.corners()))
                .setNegativeButton("取消",(d,w)->abandon()).setOnCancelListener(d->abandon()).show();
    }
    private void preview(BoardReader.Result result) {
        PhotoDraft draft=new PhotoDraft(result.cells,result.blackBottom,result.uncertain);
        LinearLayout body=column();
        TextView info=hint(body,"");
        BoardView board=new BoardView(host);board.setBackgroundResource(R.drawable.bg_board_frame);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,availableHeight());p.gravity=Gravity.CENTER_HORIZONTAL;
        body.addView(board,p);
        RadioGroup turns=new RadioGroup(host);turns.setOrientation(LinearLayout.HORIZONTAL);body.addView(turns);
        for(Piece.Kind side:new Piece.Kind[]{Piece.Kind.RED,Piece.Kind.BLACK}) {
            RadioButton b=new RadioButton(host);b.setId(View.generateViewId());b.setText(side==Piece.Kind.RED?"红方走":"黑方走");
            b.setTextColor(host.getColor(Studio.dark(host)?R.color.night_ink:R.color.day_ink));b.setOnClickListener(v->draft.turn(side));turns.addView(b,0,dp(48));
            ((LinearLayout.LayoutParams)b.getLayoutParams()).weight=1;
        }
        Button orientation=new androidx.appcompat.widget.AppCompatButton(host,null,0);
        new Studio(host).secondary(orientation);
        orientation.setMinHeight(dp(48));body.addView(orientation,-1,-2);
        Runnable draw=()->{
            board.setBoard(draft.preview());board.setFlipped(draft.blackBottom());
            int i=draft.firstUnknown(); int canonical=draft.blackBottom()?89-i:i;
            board.setSelection(i>=0,canonical/9,canonical%9);
            info.setText(host.getString(R.string.practice_check_hint, result.oriented?"":"未能确认朝向。",
                    i>=0?host.getString(R.string.practice_check_cells,draft.remaining()):"点任意格可改子。"));
            orientation.setText(draft.blackBottom()?"下方是黑方 · 点此更正":"下方是红方 · 点此更正");
        };
        orientation.setOnClickListener(v->{draft.flip();draw.run();});draw.run();
        board.setOnBoardTouchListener((row,col)->{
            int r=draft.blackBottom()?9-row:row, c=draft.blackBottom()?8-col:col;
            String[] names={"空位","红帅","红仕","红相","红马","红车","红炮","红兵","黑将","黑士","黑象","黑马","黑车","黑炮","黑卒"};
            Studio.prompt(host).setTitle("确认此处的棋子").setItems(names,(d,n)->{
                draft.edit(r,c,".KABNRCPkabnrcp".charAt(n));draw.run();
            }).setNegativeButton("返回",null).show();
        });
        dialog=Studio.prompt(host).setTitle("核对识别局面").setView(scroll(body))
                .setPositiveButton("载入练习",null).setNegativeButton("取消",(d,w)->abandon())
                .setNeutralButton("校准",(d,w)->calibrate(result.corners,"校准棋盘"))
                .setOnCancelListener(d->abandon()).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                String fen=draft.confirm();cancel();callback.ready(fen,draft.blackBottom());
            } catch(IllegalStateException invalid){info.setText(invalid.getMessage());Toast.makeText(host,invalid.getMessage(),Toast.LENGTH_LONG).show();}
        });
    }
}
