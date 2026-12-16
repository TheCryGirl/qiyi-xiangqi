package com.qiyi.board.view;

import android.content.Context;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.qiyi.board.R;

/**
 * Independent icon / title / value / chevron row. The title and value never share one
 * text run, so custom fonts and large font scales cannot push a single value character
 * to the left edge of the next line. If they do not fit side by side, the whole value
 * is placed below the title instead.
 */
public final class OptionRow extends LinearLayout {
    private final ImageView glyph;
    private final RowText words;
    private final ImageView chevron;
    private String title = "";
    private String value = "";

    public OptionRow(Context context) { this(context, null); }

    public OptionRow(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        setFocusable(true);
        setMinimumHeight(dp(56));
        setPadding(dp(16), dp(8), dp(12), dp(8));

        glyph = new ImageView(context);
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(glyph, new LayoutParams(dp(21), dp(21)));

        words = new RowText(context);
        LayoutParams textParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        textParams.setMarginStart(dp(12));
        textParams.setMarginEnd(dp(8));
        addView(words, textParams);

        chevron = new ImageView(context);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(chevron, new LayoutParams(dp(15), dp(15)));

        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
                info.setClickable(isClickable());
            }
        });
    }

    public void setRow(Studio ui, String title, String value, String symbol) {
        this.title = title == null ? "" : title;
        this.value = value == null ? "" : value;
        words.set(this.title, this.value, ui.ink, ui.muted);
        glyph.setImageDrawable(ui.icon(ui.glyph(symbol), ui.jade, 21));
        chevron.setImageDrawable(ui.icon(R.drawable.studio_ic_chev, ui.muted, 15));
        setContentDescription(this.value.isEmpty() ? this.title : this.title + "，" + this.value);
        requestLayout();
    }

    @Override public boolean performClick() {
        return isEnabled() && super.performClick();
    }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.45f);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Two independent TextViews laid out side by side or stacked; never one concatenated string. */
    private static final class RowText extends ViewGroup {
        private final TextView titleView;
        private final TextView valueView;
        private final int gap;
        private final Typeface titleFace = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private boolean sideBySide;

        RowText(Context context) {
            super(context);
            gap = dp(context, 8);
            titleView = new TextView(context);
            titleView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            titleView.setTextSize(15);
            titleView.setTypeface(titleFace);
            titleView.setMaxLines(3);
            titleView.setGravity(Gravity.START);
            addView(titleView);
            valueView = new TextView(context);
            valueView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            valueView.setTextSize(14);
            valueView.setGravity(Gravity.END);
            valueView.setMaxLines(2);
            addView(valueView);
        }

        void set(String title, String value, int ink, int muted) {
            titleView.setText(title);
            titleView.setTextColor(ink);
            valueView.setText(value);
            valueView.setTextColor(muted);
            valueView.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
            requestLayout();
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int widthMode = MeasureSpec.getMode(widthMeasureSpec);
            int widthSize = MeasureSpec.getSize(widthMeasureSpec);
            int available = Math.max(1, widthSize - getPaddingLeft() - getPaddingRight());
            boolean valued = valueView.getVisibility() == View.VISIBLE;

            measureNatural(titleView);
            int titleNatural = titleView.getMeasuredWidth();
            int valueNatural = 0;
            if (valued) {
                measureNatural(valueView);
                valueNatural = valueView.getMeasuredWidth();
            }
            sideBySide = RowFit.sideBySide(available, titleNatural, valueNatural, gap);

            int height;
            if (sideBySide) {
                titleView.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                height = titleView.getMeasuredHeight();
                if (valued) {
                    valueView.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    height = Math.max(height, valueView.getMeasuredHeight());
                }
            } else {
                titleView.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                height = titleView.getMeasuredHeight();
                if (valued) {
                    valueView.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    height += dp(getContext(), 2) + valueView.getMeasuredHeight();
                }
            }
            int width = widthMode == MeasureSpec.EXACTLY ? widthSize
                    : Math.min(widthSize, sideBySide ? titleView.getMeasuredWidth()
                    + (valued ? gap + valueView.getMeasuredWidth() : 0)
                    : Math.max(titleView.getMeasuredWidth(), valued ? valueView.getMeasuredWidth() : 0));
            if (widthMode != MeasureSpec.EXACTLY) width += getPaddingLeft() + getPaddingRight();
            setMeasuredDimension(width, height + getPaddingTop() + getPaddingBottom());
        }

        private static void measureNatural(TextView view) {
            view.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int left = getPaddingLeft();
            int right = r - l - getPaddingRight();
            int contentHeight = b - t - getPaddingTop() - getPaddingBottom();
            boolean valued = valueView.getVisibility() == View.VISIBLE;
            if (sideBySide) {
                int th = titleView.getMeasuredHeight();
                int vh = valueView.getMeasuredHeight();
                titleView.layout(left, getPaddingTop() + (contentHeight - th) / 2,
                        left + titleView.getMeasuredWidth(), getPaddingTop() + (contentHeight - th) / 2 + th);
                if (valued) {
                    valueView.layout(right - valueView.getMeasuredWidth(), getPaddingTop() + (contentHeight - vh) / 2,
                            right, getPaddingTop() + (contentHeight - vh) / 2 + vh);
                }
            } else {
                int top = getPaddingTop();
                titleView.layout(left, top, left + titleView.getMeasuredWidth(), top + titleView.getMeasuredHeight());
                top += titleView.getMeasuredHeight() + dp(getContext(), 2);
                if (valued) {
                    valueView.layout(right - valueView.getMeasuredWidth(), top, right, top + valueView.getMeasuredHeight());
                }
            }
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
