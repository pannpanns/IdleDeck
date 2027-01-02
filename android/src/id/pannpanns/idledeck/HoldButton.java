package id.pannpanns.idledeck;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

public class HoldButton extends FrameLayout {
    private static final long HOLD_DURATION_MS = 1200L;

    private final View progressFill;
    private final TextView labelView;
    private Runnable onConfirmed;
    private ValueAnimator animator;
    private boolean holding = false;
    private boolean triggered = false;
    private String idleText;
    private String holdingText;

    public HoldButton(Context context) {
        super(context);
        this.idleText = I18n.tr(context, "Hold 1.2s to Stop All Roblox", "Tahan 1.2 detik untuk Stop Semua Roblox");
        this.holdingText = I18n.tr(context, "Keep holding to stop all...", "Tahan terus untuk menghentikan semua...");
        setClickable(true);
        setClipToOutline(true);

        progressFill = new View(context);
        LayoutParams fillLp = new LayoutParams(0, LayoutParams.MATCH_PARENT);
        fillLp.gravity = Gravity.START;
        addView(progressFill, fillLp);

        labelView = new TextView(context);
        labelView.setText(idleText);
        labelView.setTextSize(14);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setSingleLine(true);
        labelView.setGravity(Gravity.CENTER);
        LayoutParams textLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        addView(labelView, textLp);
    }

    public void applyTheme(ThemePalette palette, int radiusPx, int borderPx) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(palette.dangerBg);
        bg.setCornerRadius(radiusPx);
        bg.setStroke(borderPx, palette.danger);
        setBackground(bg);

        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(palette.danger);
        fillBg.setCornerRadius(radiusPx);
        progressFill.setBackground(fillBg);

        labelView.setTextColor(palette.danger);
    }

    public void setIdleText(String text) {
        this.idleText = text;
        if (!holding) {
            labelView.setText(text);
        }
    }

    public void setHoldingText(String text) {
        this.holdingText = text;
    }

    public void setTextSizeSp(float sp) {
        labelView.setTextSize(sp);
    }

    public void setOnConfirmedListener(Runnable listener) {
        this.onConfirmed = listener;
    }

    private void setProgress(float fraction) {
        ViewGroup.LayoutParams lp = progressFill.getLayoutParams();
        lp.width = Math.round(getWidth() * fraction);
        progressFill.setLayoutParams(lp);
    }

    private void startHold() {
        cancelHold();
        holding = true;
        triggered = false;
        labelView.setText(holdingText);

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(HOLD_DURATION_MS);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float f = (Float) animation.getAnimatedValue();
                setProgress(f);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (holding && !triggered) {
                    triggered = true;
                    holding = false;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    setProgress(0f);
                    labelView.setText(idleText);
                    if (onConfirmed != null) {
                        onConfirmed.run();
                    }
                }
            }
        });
        animator.start();
    }

    private void cancelHold() {
        holding = false;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        setProgress(0f);
        labelView.setText(idleText);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                startHold();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (holding) {
                    float x = event.getX();
                    float y = event.getY();
                    if (x < -24 || y < -24 || x > getWidth() + 24 || y > getHeight() + 24) {
                        cancelHold();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (holding) {
                    cancelHold();
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }
}
