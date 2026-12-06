package cn.opengatelab.camera;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

final class PrompterSettings {
    private PrompterSettings() {}

    static AlertDialog show(Activity owner, PrompterSession session, Runnable changed) {
        LinearLayout form = new LinearLayout(owner);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(owner, 20);
        form.setPadding(pad, dp(owner, 4), pad, dp(owner, 4));

        EditText script = new EditText(owner);
        script.setHint("输入或粘贴文稿");
        script.setContentDescription("提词文稿编辑");
        script.setText(session.script());
        script.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        script.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PrompterSession.MAX_SCRIPT)});
        script.setGravity(Gravity.TOP | Gravity.START);
        script.setMinLines(4);
        script.setMaxLines(6);
        script.setTextSize(16);
        form.addView(script, new LinearLayout.LayoutParams(-1, -2));
        SeekBar font = slider(owner, form, "字号", "", PrompterSession.MIN_FONT,
                PrompterSession.MAX_FONT, session.font());
        SeekBar speed = slider(owner, form, "速度", " 字/秒", PrompterSession.MIN_SPEED,
                PrompterSession.MAX_SPEED, session.speed());
        CheckBox autoStart = new CheckBox(owner);
        autoStart.setText("开始录像时自动滚动");
        autoStart.setChecked(session.autoStart());
        form.addView(autoStart);

        ScrollView scroll = new ScrollView(owner);
        scroll.addView(form);
        scroll.setFocusableInTouchMode(true);
        AlertDialog dialog = new AlertDialog.Builder(owner).setTitle("提词器")
                .setView(scroll).setNegativeButton("取消", null)
                .setPositiveButton("保存", null).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        scroll.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String text = script.getText().toString().trim();
            session.configure(text, PrompterSession.MIN_FONT + font.getProgress(),
                    PrompterSession.MIN_SPEED + speed.getProgress(), autoStart.isChecked());
            dialog.dismiss();
            changed.run();
        });
        return dialog;
    }

    private static SeekBar slider(Activity owner, LinearLayout form, String name, String unit,
                                  int min, int max, int value) {
        TextView label = new TextView(owner);
        label.setPadding(0, dp(owner, 8), 0, 0);
        label.setText(name + "  " + value + unit);
        form.addView(label);
        SeekBar slider = new SeekBar(owner);
        slider.setContentDescription("提词" + name);
        slider.setMax(max - min);
        slider.setProgress(value - min);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                label.setText(name + "  " + (min + progress) + unit);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        form.addView(slider);
        return slider;
    }

    private static int dp(Activity owner, int size) {
        return Math.round(size * owner.getResources().getDisplayMetrics().density);
    }
}
