package com.dsh.mail;

import android.content.Context;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.ListView;

/**
 * ListView с жестом «потянуть вниз» для немедленной синхронизации почты.
 * Пока тянем — список едет вниз, освобождая место под подпись «Обновление…»;
 * после синхронизации возвращается на место.
 */
public class PullListView extends ListView {

    public interface OnPull {
        /** Тянут вниз: dy — на сколько список уже сдвинут. */
        void onPullProgress(float dy);

        /** Отпустили после порога: начинаем синхронизацию. */
        void onRefresh();

        /** Отпустили слишком рано: возвращаем список назад. */
        void onPullCancel();
    }

    private static final int HOLD_DP = 48;
    private static final int TRIGGER_DP = 56;
    private static final int MAX_DP = 84;

    private OnPull onPull;
    private float downX;
    private float downY;
    private boolean armed;
    private boolean pulling;
    private boolean refreshing;
    /** Жест уже превратился в обновление — палец больше не двигает список. */
    private boolean autoReleased;

    public PullListView(Context c) {
        super(c);
    }

    public PullListView(Context c, AttributeSet a) {
        super(c, a);
    }

    public PullListView(Context c, AttributeSet a, int defStyle) {
        super(c, a, defStyle);
    }

    public void setOnPull(OnPull l) {
        onPull = l;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private boolean atTop() {
        if (getChildCount() == 0) return true;
        return getFirstVisiblePosition() == 0 && getChildAt(0).getTop() >= -dp(2);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                // Новый жест разрешён и во время идущей синхронизации: повторный
                // свайп вниз должен поставить ещё одно обновление в очередь.
                armed = atTop();
                pulling = false;
                autoReleased = false;
                break;
            case MotionEvent.ACTION_MOVE: {
                // Обновление уже запущено (в том числе автоматически, как только
                // показалась строка «Обновление…»): не даём пальцу снова тащить
                // список и не отдаём жест строкам.
                if (autoReleased) return true;
                if (!armed) break;
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                boolean vertical = dy > Math.abs(dx) * 1.5f;
                if (!pulling && vertical && dy > dp(8)) {
                    pulling = true;
                    // Вниз поехали — значит это не долгое нажатие на чат.
                    // Без отмены ListView успевал выделить строку под пальцем.
                    cancelPressed(e);
                }
                if (pulling) {
                    float shift = Math.max(0, Math.min(dy * 0.55f, dp(MAX_DP)));
                    setTranslationY(shift);
                    if (onPull != null) onPull.onPullProgress(shift);
                    // Строка «Обновление…» показалась целиком — запускаем
                    // синхронизацию сами, не дожидаясь, пока отпустят палец.
                    if (shift >= dp(HOLD_DP)) startRefresh();
                    return true;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (autoReleased) {
                    // Обновление запущено жестом: отпускание пальца ничего не меняет.
                    armed = false;
                    pulling = false;
                    return true;
                }
                if (!pulling) {
                    armed = false;
                    break;
                }
                float shift = getTranslationY();
                boolean fire = e.getActionMasked() == MotionEvent.ACTION_UP
                        && shift >= dp(TRIGGER_DP);
                armed = false;
                pulling = false;
                // Список не должен решить, что это был тап по чату.
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.onTouchEvent(cancel);
                cancel.recycle();
                if (fire) {
                    refreshing = true;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    animate().translationY(dp(HOLD_DP)).setDuration(120).start();
                    if (onPull != null) onPull.onRefresh();
                } else {
                    if (shift > 0 && onPull != null) onPull.onPullCancel();
                    animateToZero();
                }
                return true;
            }
            default:
                break;
        }
        return super.onTouchEvent(e);
    }

    /** Автоматический запуск обновления, как только проявилась подпись. */
    private void startRefresh() {
        refreshing = true;
        autoReleased = true;
        pulling = false;
        armed = false;
        // Отпускаем строки: иначе под пальцем может остаться нажатой карточка.
        MotionEvent cancel = MotionEvent.obtain(System.currentTimeMillis(),
                System.currentTimeMillis(), MotionEvent.ACTION_CANCEL, downX, downY, 0);
        cancelPressed(cancel);
        cancel.recycle();
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        // Список сразу возвращается на место, пока палец ещё на экране:
        // дальше обновление идёт в фоне, а состояние видно по 🔄 у ящика.
        animateToZero();
        if (onPull != null) onPull.onRefresh();
    }

    /** Снимает нажатие/долгое нажатие с ListView, не трогая сам жест. */
    private void cancelPressed(MotionEvent e) {
        try {
            cancelLongPress();
            setPressed(false);
            MotionEvent cancel = MotionEvent.obtain(e.getDownTime(), e.getEventTime(),
                    MotionEvent.ACTION_CANCEL, e.getX(), e.getY(), 0);
            super.onTouchEvent(cancel);
            cancel.recycle();
        } catch (Throwable ignored) {
        }
    }

    /** Синхронизация закончилась: список возвращается на место. */
    public void finishRefresh() {
        refreshing = false;
        pulling = false;
        armed = false;
        // autoReleased сбрасываем только на новом ACTION_DOWN: если синхронизация
        // успела закончиться, пока палец ещё на экране, остаток жеста не должен
        // снова тянуть список или выделять строку.
        animateToZero();
    }

    private void animateToZero() {
        animate().translationY(0).setDuration(180).start();
    }
}
