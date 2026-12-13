package com.cjd.ziijhaypack;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Pack's modern dialog (v0.15): a custom Dialog with a 24dp
 * rounded card, iOS-style stacked pill buttons and a dimmed
 * background — no stock AlertDialog look anywhere. Colors
 * resolve from the app theme attrs, so light/dark and every
 * accent work. Modeled on Wake's WakeDialog.
 *
 * Content scrolls inside the card (capped at ~55% of the
 * screen) while the title and buttons stay pinned. Back and
 * tap-outside dismiss; dismissing a dialog never cancels a
 * running pack/restore job (jobs live in PackService).
 */
public final class CjDialog {

    public enum Style { PRIMARY, SOFT, DESTRUCTIVE }

    public static final class Button {
        public final String text;
        public final Style style;
        public final Runnable onClick;
        /** True (default): tapping dismisses the dialog. */
        public boolean dismiss = true;

        public Button(String text, Style style, Runnable onClick) {
            this.text = text;
            this.style = style;
            this.onClick = onClick;
        }

        public Button keepOpen() { dismiss = false; return this; }
    }

    public interface ItemClick {
        void onItem(int index);
    }

    /** A shown dialog plus its pill buttons, for callers that
     *  need to change a button while the dialog is up (the
     *  update popup's download state). */
    public static final class Shown {
        public final Dialog dialog;
        public final TextView[] buttons;

        Shown(Dialog dialog, TextView[] buttons) {
            this.dialog = dialog;
            this.buttons = buttons;
        }

        public void setButtonEnabled(int index, boolean enabled) {
            TextView b = buttons[index];
            b.setEnabled(enabled);
            b.setAlpha(enabled ? 1f : 0.45f);
        }

        public void setButtonText(int index, String text) {
            buttons[index].setText(text);
        }
    }

    private CjDialog() {}

    /** Plain body text for a dialog (15sp, soft ink). The
     *  card supplies the padding and the scroll cap. */
    public static TextView bodyText(Activity activity,
                                    CharSequence text) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(attr(activity, R.attr.appInkSoft, 0xFF636366));
        return t;
    }

    public static Shown show(Activity activity, String title,
                             View content, Button... buttons) {
        return show(activity, title, content, false, false, buttons);
    }

    /**
     * @param blur       blur what is behind the card (Android
     *                   12+), for dialogs that had it before
     * @param selfCapped true when the content already caps
     *                   its own scrolling (the update popup,
     *                   whose progress must stay pinned);
     *                   otherwise content is wrapped in a
     *                   scroll capped at ~55% of the screen
     */
    public static Shown show(Activity activity, String title,
                             View content, boolean blur,
                             boolean selfCapped, Button... buttons) {
        return build(activity, title, content, blur, selfCapped,
                null, null, buttons);
    }

    /** A choice dialog: message text, then tappable rows.
     *  Tapping a row dismisses, then reports the choice —
     *  the same order the stock item list used. */
    public static Shown showList(Activity activity, String title,
                                 CharSequence message,
                                 String[] items, boolean blur,
                                 ItemClick onItem, Button... buttons) {
        return build(activity, title, null, blur, false,
                message, new ListSpec(items, onItem), buttons);
    }

    private static final class ListSpec {
        final String[] items;
        final ItemClick onItem;

        ListSpec(String[] items, ItemClick onItem) {
            this.items = items;
            this.onItem = onItem;
        }
    }

    private static Shown build(Activity activity, String title,
                               View content, boolean blur,
                               boolean selfCapped,
                               CharSequence message,
                               ListSpec list, Button... buttons) {
        int ink = attr(activity, R.attr.appInk, Color.BLACK);
        int inkSoft = attr(activity, R.attr.appInkSoft, 0xFF636366);
        int accentInk = attr(activity, R.attr.appAccentInk,
                Color.WHITE);
        int error = attr(activity, R.attr.appError, 0xFFE5484D);
        int line = attr(activity, R.attr.appLine, 0xFFDCDCE0);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.card_bg);
        root.setPadding(dp(activity, 22), dp(activity, 20),
                dp(activity, 22), dp(activity, 16));

        if (title != null && !title.isEmpty()) {
            TextView t = new TextView(activity);
            t.setText(title);
            t.setTextSize(19);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(ink);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            root.addView(t, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // Everything between the title and the buttons lives
        // in one capped scroll, so long help text scrolls
        // inside the card and the buttons stay pinned.
        LinearLayout middle = new LinearLayout(activity);
        middle.setOrientation(LinearLayout.VERTICAL);
        if (message != null) {
            TextView m = new TextView(activity);
            m.setText(message);
            m.setTextSize(15);
            m.setTextColor(inkSoft);
            middle.addView(m, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (content != null) {
            middle.addView(content, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        final TextView[] rows = list == null
                ? new TextView[0] : new TextView[list.items.length];
        if (list != null) {
            for (int i = 0; i < list.items.length; i++) {
                if (i > 0) {
                    View divider = new View(activity);
                    divider.setBackgroundColor(line);
                    middle.addView(divider,
                            new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    1));
                }
                TextView row = new TextView(activity);
                row.setText(list.items[i]);
                row.setTextSize(16);
                row.setTextColor(ink);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(activity, 2), dp(activity, 14),
                        dp(activity, 2), dp(activity, 14));
                row.setClickable(true);
                UiAnim.pressable(row);
                rows[i] = row;
                middle.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }
        if (middle.getChildCount() > 0) {
            LinearLayout.LayoutParams mlp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(activity, 10);
            if (selfCapped) {
                root.addView(middle, mlp);
            } else {
                ScrollView scroll = new ScrollView(activity) {
                    @Override
                    protected void onMeasure(int widthSpec,
                                             int heightSpec) {
                        int max = (int) (getResources()
                                .getDisplayMetrics().heightPixels
                                * 0.55f);
                        super.onMeasure(widthSpec,
                                View.MeasureSpec.makeMeasureSpec(
                                        max, View.MeasureSpec.AT_MOST));
                    }
                };
                scroll.setVerticalScrollBarEnabled(false);
                scroll.addView(middle);
                root.addView(scroll, mlp);
            }
        }

        TextView[] buttonViews = new TextView[buttons.length];
        for (int i = 0; i < buttons.length; i++) {
            Button b = buttons[i];
            TextView btn = new TextView(activity);
            btn.setText(b.text);
            btn.setTextSize(16);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(activity, 14), dp(activity, 13),
                    dp(activity, 14), dp(activity, 13));
            btn.setClickable(true);
            switch (b.style) {
                case PRIMARY:
                    btn.setBackgroundResource(
                            R.drawable.btn_primary);
                    btn.setTextColor(accentInk);
                    break;
                case DESTRUCTIVE:
                    btn.setBackgroundResource(R.drawable.btn_soft);
                    btn.setTextColor(error);
                    break;
                default:
                    btn.setBackgroundResource(R.drawable.btn_soft);
                    btn.setTextColor(ink);
                    break;
            }
            UiAnim.pressable(btn);
            LinearLayout.LayoutParams blp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(activity, 10);
            root.addView(btn, blp);
            buttonViews[i] = btn;
        }

        Dialog dialog = new Dialog(activity);
        dialog.setContentView(root);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(
                    new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.5f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            if (blur
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.setBlurBehindRadius(60);
                w.setAttributes(lp);
            }
            w.setSoftInputMode(WindowManager.LayoutParams
                    .SOFT_INPUT_ADJUST_RESIZE);
            int screenW = activity.getResources()
                    .getDisplayMetrics().widthPixels;
            int width = Math.min(dp(activity, 420),
                    (int) (screenW * 0.9f));
            w.setLayout(width,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.setWindowAnimations(
                    android.R.style.Animation_Dialog);
        }
        // Wire taps now that the dialog exists: dismiss first
        // (unless keepOpen), then run the action, so an action
        // that opens the next screen never fights this card.
        for (int i = 0; i < buttons.length; i++) {
            final Button b = buttons[i];
            buttonViews[i].setOnClickListener(v -> {
                if (b.dismiss) dialog.dismiss();
                if (b.onClick != null) b.onClick.run();
            });
        }
        if (list != null) {
            for (int i = 0; i < rows.length; i++) {
                final int index = i;
                rows[i].setOnClickListener(v -> {
                    dialog.dismiss();
                    if (list.onItem != null) list.onItem.onItem(index);
                });
            }
        }
        dialog.show();
        return new Shown(dialog, buttonViews);
    }

    private static int attr(Activity a, int attrId, int fallback) {
        TypedValue tv = new TypedValue();
        return a.getTheme().resolveAttribute(attrId, tv, true)
                ? tv.data : fallback;
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources()
                .getDisplayMetrics().density);
    }
}
