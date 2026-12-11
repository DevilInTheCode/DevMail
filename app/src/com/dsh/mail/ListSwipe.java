package com.dsh.mail;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ListView;

/**
 * Горизонтальный свайп по строке списка. Жест живёт на самом ListView, потому что
 * строки-children не получают MOVE, если не съели DOWN — а съесть DOWN значит
 * сломать обычные тапы и долгие нажатия.
 */
public class ListSwipe implements View.OnTouchListener {

    /** Что именно двигать в строке (карточку без подложки, пузырь целиком и т.п.). */
    public interface Content {
        View of(View row);
    }

    public interface Callback {
        /** dir: +1 — вправо, -1 — влево. */
        void onSwipe(int position, int dir);
    }

    /**
     * Прогресс свайпа: dir +1 — вправо, -1 — влево, 0 — направление ещё не
     * определено; progress 0…1. Позволяет плавно показывать только активную
     * кнопку, а не обе сразу.
     */
    public interface Reveal {
        void onDrag(View row, boolean dragging, int dir, float progress);
    }

    private final ListView list;
    private final boolean rightOnly;
    /** Свайп вправо срабатывает сразу, без сдвига и «выделения» строки. */
    private final boolean instantRight;
    private final Content content;
    private final Callback cb;
    private final int slop;
    private final int maxShift;
    private float downX;
    private float downY;
    private float startX;
    private boolean active;
    private boolean instantFired;
    private int instantPos = -1;
    private int shift;
    private View moving;
    private View movingRow;
    private Reveal reveal;
    private int pos = -1;

    public ListSwipe(ListView list, boolean rightOnly, Content content, Callback cb) {
        this(list, rightOnly, false, content, cb);
    }

    public ListSwipe(ListView list, boolean rightOnly, boolean instantRight,
                     Content content, Callback cb) {
        this.list = list;
        this.rightOnly = rightOnly;
        this.instantRight = instantRight;
        this.content = content;
        this.cb = cb;
        this.slop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        this.maxShift = Ui.dp(list.getContext(), 104);
    }

    public void setReveal(Reveal r) {
        reveal = r;
    }

    /** Идёт ли сейчас горизонтальный жест (долгое нажатие надо игнорировать). */
    public boolean isActive() {
        return active;
    }

    public void attach() {
        list.setOnTouchListener(this);
    }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                active = false;
                shift = 0;
                moving = null;
                pos = -1;
                instantFired = false;
                instantPos = -1;
                return false;
            case MotionEvent.ACTION_MOVE: {
                if (instantFired) return true;
                if (!active) {
                    float fx = e.getX() - downX;
                    float fy = e.getY() - downY;
                    if (instantRight && fx > slop * 1.5f && fx > Math.abs(fy) * 1.2f) {
                        int p = list.pointToPosition((int) downX, (int) downY);
                        if (p >= 0) {
                            instantFired = true;
                            instantPos = p;
                            cancelListGesture(e);
                        }
                        return true;
                    }
                }
                if (!active) {
                    float dx0 = e.getX() - downX;
                    float dy0 = e.getY() - downY;
                    if (Math.abs(dx0) <= slop || Math.abs(dx0) <= Math.abs(dy0) * 1.5f) return false;
                    if (rightOnly && dx0 < 0) return false;
                    int p = list.pointToPosition((int) downX, (int) downY);
                    if (p < 0) return false;
                    View row = list.getChildAt(p - list.getFirstVisiblePosition());
                    if (row == null) return false;
                    View target = content.of(row);
                    if (target == null) return false;
                    moving = target;
                    movingRow = row;
                    if (reveal != null) reveal.onDrag(row, true, 0, 0f);
                    pos = p;
                    active = true;
                    startX = e.getX();
                    shift = 0;
                    cancelListGesture(e);
                }
                float dx = e.getX() - startX;
                if (rightOnly && dx < 0) dx = 0;
                dx = Math.max(-maxShift, Math.min(maxShift, dx));
                shift = (int) dx;
                moving.setTranslationX(shift);
                if (reveal != null && movingRow != null) {
                    int dir = shift == 0 ? 0 : (shift > 0 ? 1 : -1);
                    float progress = Math.min(1f, Math.abs(shift) / (float) maxShift);
                    reveal.onDrag(movingRow, true, dir, progress);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!active) {
                    if (instantFired) {
                        boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                        int p = instantPos;
                        instantFired = false;
                        instantPos = -1;
                        if (up && p >= 0) {
                            list.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                            cb.onSwipe(p, 1);
                        }
                        return true;
                    }
                    return false;
                }
                active = false;
                boolean fire = e.getActionMasked() == MotionEvent.ACTION_UP
                        && Math.abs(shift) > maxShift * 0.55f;
                final View mv = moving;
                if (mv != null) mv.animate().translationX(0).setDuration(140).start();
                int dir = shift > 0 ? 1 : -1;
                int p = pos;
                moving = null;
                if (reveal != null && movingRow != null) reveal.onDrag(movingRow, false, dir, 0f);
                movingRow = null;
                pos = -1;
                shift = 0;
                if (fire) {
                    if (mv != null) mv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    cb.onSwipe(p, dir);
                }
                return true;
            }
            default:
                return false;
        }
    }

    /**
     * ListView уже получил ACTION_DOWN (мы вернули false), поэтому его таймер
     * долгого нажатия продолжает тикать. Отменяем и сам таймер, и начатый жест,
     * иначе свайп вправо превращается в случайное «выделение» диалога.
     */
    private void cancelListGesture(MotionEvent e) {
        try {
            list.cancelLongPress();
            list.setPressed(false);
            MotionEvent cancel = MotionEvent.obtain(e.getDownTime(), e.getEventTime(),
                    MotionEvent.ACTION_CANCEL, e.getX(), e.getY(), 0);
            list.onTouchEvent(cancel);
            cancel.recycle();
        } catch (Throwable ignored) {
        }
    }
}
