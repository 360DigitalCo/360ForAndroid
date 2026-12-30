package com.search360.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** A mail row that can be swiped right to archive or left to trash. */
final class MailSwipe extends FrameLayout {
    private static final float ARM_RATIO = 0.35f;

    private final View row;
    private final View archiveIcon;
    private final View trashIcon;
    private final Runnable onArchive;
    private final Runnable onTrash;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int slop;
    private float downX;
    private float downY;
    private float offset;
    private float reveal;
    private boolean dragging;
    private boolean armed;
    private boolean leaving;
    private VelocityTracker velocity;
    private ValueAnimator grow;

    MailSwipe(Context context, View row, Runnable onArchive, Runnable onTrash) {
        super(context);
        this.row = row;
        this.onArchive = onArchive;
        this.onTrash = onTrash;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setWillNotDraw(false);
        archiveIcon = icon("archive", Gravity.START);
        trashIcon = icon("trash", Gravity.END);
        addView(row);
    }

    private View icon(String name, int side) {
        View view = Ui.icon(getContext(), name, 22, Ui.MUT);
        LayoutParams params = new LayoutParams(Ui.dp(22), Ui.dp(22), side | Gravity.CENTER_VERTICAL);
        params.leftMargin = Ui.dp(24);
        params.rightMargin = Ui.dp(24);
        view.setVisibility(INVISIBLE);
        addView(view, params);
        return view;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (offset == 0) {
            return;
        }
        boolean archive = offset > 0;
        float left = archive ? 0 : getWidth() + offset;
        float right = archive ? offset : getWidth();
        canvas.save();
        canvas.clipRect(left, 0, right, getHeight());
        paint.setColor((Ui.MUT & 0x00FFFFFF) | 0x26000000);
        canvas.drawRect(left, 0, right, getHeight(), paint);
        paint.setColor(archive ? Ui.ACC : Ui.BAD);
        float centre = archive ? Ui.dp(35) : getWidth() - Ui.dp(35);
        canvas.drawCircle(centre, getHeight() / 2f, reveal * getWidth() * 1.1f, paint);
        canvas.restore();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (leaving) {
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
            dragging = false;
            return false;
        }
        return event.getActionMasked() == MotionEvent.ACTION_MOVE && startsDrag(event);
    }

    private boolean startsDrag(MotionEvent event) {
        float dx = event.getRawX() - downX;
        float dy = event.getRawY() - downY;
        if (Math.abs(dx) <= slop || Math.abs(dx) <= Math.abs(dy) * 1.5f) {
            return false;
        }
        dragging = true;
        getParent().requestDisallowInterceptTouchEvent(true);
        row.setPressed(false);
        row.cancelLongPress();
        row.setBackgroundColor(Ui.BG);
        velocity = VelocityTracker.obtain();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (leaving) {
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (dragging || startsDrag(event)) {
                    velocity.addMovement(event);
                    slide(event.getRawX() - downX);
                }
                return true;
            case MotionEvent.ACTION_UP:
                release(true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                release(false);
                return true;
            default:
                return true;
        }
    }

    private void slide(float dx) {
        offset = dx;
        row.setTranslationX(dx);
        archiveIcon.setVisibility(dx > 0 ? VISIBLE : INVISIBLE);
        trashIcon.setVisibility(dx < 0 ? VISIBLE : INVISIBLE);
        boolean past = Math.abs(dx) > getWidth() * ARM_RATIO;
        if (past != armed) {
            arm(past);
        }
        invalidate();
    }

    private void arm(boolean on) {
        armed = on;
        if (on) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        if (grow != null) {
            grow.cancel();
        }
        grow = ValueAnimator.ofFloat(reveal, on ? 1f : 0f);
        grow.setDuration(260);
        grow.addUpdateListener(animation -> {
            reveal = (float) animation.getAnimatedValue();
            invalidate();
        });
        grow.start();
        for (View view : new View[]{archiveIcon, trashIcon}) {
            ((ImageView) view).setColorFilter(on ? 0xFFFFFFFF : Ui.MUT);
            view.animate().scaleX(on ? 1.35f : 1f).scaleY(on ? 1.35f : 1f)
                .setDuration(220).setInterpolator(new OvershootInterpolator(3f));
        }
    }

    private void release(boolean lifted) {
        if (!dragging) {
            return;
        }
        dragging = false;
        velocity.computeCurrentVelocity(1000);
        float speed = velocity.getXVelocity();
        velocity.recycle();
        velocity = null;
        boolean flung = Math.abs(speed) > Ui.dp(900) && speed * offset > 0 && Math.abs(offset) > Ui.dp(48);
        if (lifted && (armed || flung)) {
            leave();
            return;
        }
        ValueAnimator back = ValueAnimator.ofFloat(offset, 0f);
        back.setDuration(240);
        back.setInterpolator(new OvershootInterpolator(1.2f));
        back.addUpdateListener(animation -> slide((float) animation.getAnimatedValue()));
        back.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                offset = 0;
                row.setTranslationX(0);
                row.setBackground(Ui.ripple(null));
                invalidate();
            }
        });
        back.start();
    }

    private void leave() {
        leaving = true;
        final boolean archive = offset > 0;
        if (!armed) {
            arm(true);
        }
        ValueAnimator out = ValueAnimator.ofFloat(offset, archive ? getWidth() : -getWidth());
        out.setDuration(180);
        out.addUpdateListener(animation -> slide((float) animation.getAnimatedValue()));
        out.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                collapse(archive ? onArchive : onTrash);
            }
        });
        out.start();
    }

    private void collapse(final Runnable done) {
        final ViewGroup.LayoutParams params = getLayoutParams();
        ValueAnimator shrink = ValueAnimator.ofInt(getHeight(), 0);
        shrink.setDuration(180);
        shrink.setInterpolator(new DecelerateInterpolator());
        shrink.addUpdateListener(animation -> {
            params.height = (int) animation.getAnimatedValue();
            setLayoutParams(params);
        });
        shrink.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                done.run();
            }
        });
        shrink.start();
    }
}
