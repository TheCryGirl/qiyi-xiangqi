package com.qiyi.board.assist;

import static android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
import static android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
import static android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
import static android.view.WindowManager.LayoutParams.MATCH_PARENT;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
import static android.view.WindowManager.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.qiyi.board.R;
import com.qiyi.board.model.Piece;
import com.qiyi.board.view.Studio;
import java.util.function.Consumer;

/** Main-thread only. The drawing surface never handles input; the small controls own their taps. */
public final class GuideOverlay implements ScreenCoach.Display {
    private final Context context;
    private final Runnable toggle, resync, stop;
    private final Consumer<Piece.Kind> chooseTurn;
    private WindowManager windows;
    private ArrowView drawing;
    private Controls controls;

    public GuideOverlay(Context context, Runnable toggle, Runnable resync, Runnable stop,
                        Consumer<Piece.Kind> chooseTurn) {
        this.context = context;
        this.toggle = toggle;
        this.resync = resync;
        this.stop = stop;
        this.chooseTurn = chooseTurn;
    }

    public void show() {
        checkMain();
        if (drawing != null) return;
        Context ui = context;
        if (Build.VERSION.SDK_INT >= 30) {
            // A service is not a visual context. Use the display of the full-screen capture.
            Display screen = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            ui = context.createDisplayContext(screen).createWindowContext(TYPE_APPLICATION_OVERLAY, null);
        }
        float limit = 1f;
        if (Build.VERSION.SDK_INT >= 31) {
            InputManager input = ui.getSystemService(InputManager.class);
            limit = input == null ? 0 : input.getMaximumObscuringOpacityForTouch();
        }
        LayoutParams layer = new LayoutParams(MATCH_PARENT, MATCH_PARENT, TYPE_APPLICATION_OVERLAY,
                FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        layer.alpha = ArrowGeometry.windowAlpha(limit);
        if (layer.alpha == 0) throw new IllegalStateException("系统未允许透明指引层");
        if (Build.VERSION.SDK_INT >= 30) layer.setFitInsetsTypes(0);
        windows = ui.getSystemService(WindowManager.class);
        try {
            drawing = new ArrowView(ui);
            controls = new Controls(ui);
            windows.addView(drawing, layer);
            windows.addView(controls, controls.position);
        } catch (RuntimeException failure) {
            close(); // The second window can fail independently, e.g. on permission revocation.
            throw failure;
        }
    }

    @Override public void status(String shortText, boolean paused) {
        checkMain();
        if (controls == null) return;
        if (paused) clear();
        controls.status(shortText, paused);
    }

    @Override public void detail(String text) {
        checkMain();
        if(controls==null)return;
        controls.reason.setText(text);
        controls.detailScroll.scrollTo(0,0);
    }

    @Override public void arrow(String uci, boolean blackBottom, float[] corners, boolean alternate) {
        checkMain();
        if (drawing == null || controls.paused) return;
        drawing.uci = uci;
        drawing.blackBottom = blackBottom;
        drawing.corners = corners != null && corners.length == 4 ? corners.clone() : null;
        drawing.alternate = alternate;
        drawing.invalidate();
    }

    @Override public void clear() {
        checkMain();
        if (drawing == null) return;
        drawing.corners = null;
        drawing.uci = null;
        drawing.invalidate();
    }

    public void close() {
        checkMain();
        WindowManager manager = windows;
        Controls oldControls = controls;
        ArrowView oldDrawing = drawing;
        controls = null;
        drawing = null;
        windows = null;
        try {
            remove(manager, oldControls);
        } finally {
            remove(manager, oldDrawing);
        }
    }

    private static void remove(WindowManager manager, View view) {
        if (view == null) return;
        try {
            manager.removeViewImmediate(view);
        } catch (IllegalArgumentException ignored) {
            // Not added yet or already detached by the window manager.
        }
    }

    private static void checkMain() {
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("请在主线程操作指引层");
    }

    private final class Controls extends LinearLayout {
        final WindowManager.LayoutParams position;
        private final TextView badge, pause, reason;
        private final View detailScroll;
        private final LinearLayout menu;
        private final int slop;
        private final Rect frame = new Rect();
        private final int[] origin = new int[2];
        private float downX, downY;
        private int startX, startY;
        private boolean paused;

        Controls(Context ui) {
            super(ui);
            position = new WindowManager.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, TYPE_APPLICATION_OVERLAY,
                    FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            position.gravity = Gravity.TOP | Gravity.START;
            position.x = Studio.prefs(context).getBoolean("badgeRight",false)
                    ?Math.max(dp(8),getResources().getDisplayMetrics().widthPixels-dp(128)):dp(8);
            position.y = dp(4);
            slop = ViewConfiguration.get(ui).getScaledTouchSlop();
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xF51A2934);
            background.setCornerRadius(dp(24));
            setBackground(background);
            badge = label("等待棋盘", 0xFF72F6DC, this::expandOrCollapse);
            badge.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            badge.setEllipsize(null);
            badge.setHorizontallyScrolling(false);
            badge.setMaxLines(2);
            addView(badge);
            menu = new LinearLayout(ui);
            menu.setOrientation(VERTICAL);
            detailScroll=android.view.LayoutInflater.from(ui).inflate(R.layout.guide_detail,menu,false);
            reason=detailScroll.findViewById(R.id.guide_reason);
            menu.addView(detailScroll);
            LinearLayout turns=new LinearLayout(ui);
            for(Piece.Kind side:new Piece.Kind[]{Piece.Kind.RED,Piece.Kind.BLACK}){
                boolean red=side==Piece.Kind.RED;
                TextView item=label(red?"重建·红走":"重建·黑走",red?0xffffac91:0xffc4dcff,()->chooseTurn.accept(side));
                item.setPadding(dp(2),0,dp(2),0);
                item.setContentDescription(red?"从当前盘重新记谱，红方走":"从当前盘重新记谱，黑方走");
                turns.addView(item,new LinearLayout.LayoutParams(0,dp(48),1));
            }
            menu.addView(turns,MATCH_PARENT,WRAP_CONTENT);
            LinearLayout actions=new LinearLayout(ui);
            pause = label("暂停", 0xFFFFFFFF, toggle);
            TextView reset=label("校准", 0xFFFFFFFF, resync);
            reset.setContentDescription("结束共享并返回校准和同步");
            for(TextView item:new TextView[]{pause,reset,label("停止",0xFFFFB69C,stop)}){
                item.setPadding(dp(3),0,dp(3),0);
                item.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                actions.addView(item,new LinearLayout.LayoutParams(0,dp(52),1));
            }
            menu.addView(actions,MATCH_PARENT,WRAP_CONTENT);
            menu.setVisibility(GONE);
            addView(menu,Math.min(dp(234),getResources().getDisplayMetrics().widthPixels-dp(24)),WRAP_CONTENT);
        }

        private int dp(int value) {
            return Math.round(value * getResources().getDisplayMetrics().density);
        }

        private TextView label(String text, int color, Runnable action) {
            TextView item = new TextView(getContext());
            item.setText(text);
            item.setTextColor(color);
            item.setTextSize(14);
            item.setSingleLine();
            item.setEllipsize(TextUtils.TruncateAt.END);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(12), 0, dp(12), 0);
            item.setMinWidth(dp(48));
            item.setMaxWidth(dp(120));
            item.setMinHeight(dp(48));
            item.setOnClickListener(v -> {
                if (controls != this) return;
                if (v != badge) menu.setVisibility(GONE);
                action.run();
            });
            return item;
        }

        void status(String text, boolean paused) {
            this.paused = paused;
            badge.setText(TextUtils.isEmpty(text) ? (paused ? "已暂停" : "等待棋盘") : text);
            badge.setTextColor(paused ? 0xFFFFCB83 : 0xFF72F6DC);
            pause.setText(paused ? "继续" : "暂停");
        }

        private void expandOrCollapse() {
            if (menu.getVisibility() == VISIBLE) {
                menu.setVisibility(GONE);
                return;
            }
            // A menu in the captured image could be mistaken for a changed board.
            if (!paused) toggle.run();
            if (controls == this) menu.setVisibility(VISIBLE);
        }

        // Leave taps to the real label views; intercept only a drag of the badge.
        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getRawX();
                downY = event.getRawY();
                startX = position.x;
                startY = position.y;
                getLocationOnScreen(origin);
                getWindowVisibleDisplayFrame(frame);
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                    && downY < origin[1] + badge.getHeight()
                    && Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > slop) {
                drag(event);
                return true;
            }
            return false;
        }

        @Override public boolean performClick() {
            super.performClick();
            return badge.performClick();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) drag(event);
            if (event.getActionMasked() == MotionEvent.ACTION_UP &&
                    Math.hypot(event.getRawX()-downX,event.getRawY()-downY)<=slop) performClick();
            return true;
        }

        private void drag(MotionEvent event) {
            if (controls != this) return;
            int dx = Math.round(event.getRawX() - downX);
            int dy = Math.round(event.getRawY() - downY);
            dx = Math.max(frame.left - origin[0], Math.min(dx, frame.right - origin[0] - getWidth()));
            dy = Math.max(frame.top - origin[1], Math.min(dy, frame.bottom - origin[1] - getHeight()));
            position.x = Math.max(0, startX + (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -dx : dx));
            position.y = Math.max(0, startY + dy);
            windows.updateViewLayout(this, position);
        }
    }

    private static final class ArrowView extends View {
        private final float lineScale;
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] origin = new int[2];
        private String uci;
        private float[] corners;
        private boolean blackBottom, alternate;

        ArrowView(Context context) {
            super(context);
            lineScale=switch(Studio.prefs(context).getInt("stroke",1)){
                case 0 -> .041f;
                case 2 -> .071f;
                default -> .055f;
            };
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (corners == null) return;
            // The actual window origin is available only after attachment and layout.
            getLocationOnScreen(origin);
            ArrowGeometry g = ArrowGeometry.map(uci, blackBottom, corners, origin[0], origin[1]);
            if (g == null) return;
            float dx = g.toX - g.fromX, dy = g.toY - g.fromY;
            float length = (float) Math.hypot(dx, dy);
            if (length < 1) return;
            int save = canvas.save();
            canvas.translate(g.fromX, g.fromY);
            canvas.rotate((float) Math.toDegrees(Math.atan2(dy, dx)));
            pen.setColor(alternate ? 0xFFFF7800 : 0xFF00B79F);
            pen.setStrokeWidth(g.cell * lineScale);
            float ring = 0.40f * g.cell, gap = 0.23f * g.cell;
            canvas.drawCircle(0, 0, ring, pen);
            float pitch = length / g.intervals;
            for (int i = 0; i < g.intervals; i++) {
                // Leave a hole at every crossed intersection (in particular, the cannon screen).
                float start = i == 0 ? ring : i * pitch + gap;
                canvas.drawLine(start, 0, (i + 1) * pitch - gap, 0, pen);
            }
            float tip = length - gap;
            float base = tip - 0.20f * g.cell;
            canvas.drawLine(base, -0.13f * g.cell, tip, 0, pen);
            canvas.drawLine(base, 0.13f * g.cell, tip, 0, pen);
            canvas.restoreToCount(save);
        }
    }
}
