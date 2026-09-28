package io.github.cctyl.nokia.keycore.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import io.github.cctyl.nokia.keycore.KeydroidxClient;
import io.github.cctyl.nokia.keycore.R;
import io.github.cctyl.nokia.common.model.KeydroidxKeyAction;
import io.github.cctyl.nokia.keycore.model.KeydroidxKeyBinding;

/**
 * 独立的诺基亚物理按键配置向导 Activity
 */
public class KeydroidxKeyWizardActivity extends AppCompatActivity {

    public static void start(Context context) {
        Intent intent = new Intent(context, KeydroidxKeyWizardActivity.class);
        if (!(context instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    private static final int[] STEPS = {
            KeydroidxKeyAction.ACTION_UP,
            KeydroidxKeyAction.ACTION_DOWN,
            KeydroidxKeyAction.ACTION_LEFT,
            KeydroidxKeyAction.ACTION_RIGHT,
            KeydroidxKeyAction.ACTION_SELECT,
            KeydroidxKeyAction.ACTION_SOFT_LEFT,
            KeydroidxKeyAction.ACTION_SOFT_RIGHT,
            KeydroidxKeyAction.ACTION_LOCK_SCREEN,
            KeydroidxKeyAction.ACTION_CALL
    };

    private static final String[] STEP_NAMES = {
            "【上】键 (UP)",
            "【下】键 (DOWN)",
            "【左】键 (LEFT)",
            "【右】键 (RIGHT)",
            "【确定】键 (SELECT/OK)",
            "【左软键】 (SOFT_LEFT)",
            "【右软键】 (SOFT_RIGHT)",
            "【锁屏/挂机】键 (LOCK)",
            "【拨号/通话】键 (CALL)"
    };

    private TextView tvStepIndicator;
    private TextView tvKeyPrompt;
    private TextView tvCapturedInfo;
    private Button btnSkip;
    private TextView btnCancel;

    private int currentStepIndex = 0;
    private KeydroidxKeyBinding draftBinding;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean isWaitingNext = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_keydroidx_key_wizard);

        tvStepIndicator = findViewById(R.id.tvStepIndicator);
        tvKeyPrompt = findViewById(R.id.tvKeyPrompt);
        tvCapturedInfo = findViewById(R.id.tvCapturedInfo);
        btnSkip = findViewById(R.id.btnSkip);
        btnCancel = findViewById(R.id.btnCancel);

        draftBinding = KeydroidxClient.get(this).getBinding().clone();

        btnSkip.setOnClickListener(v -> nextStep());
        btnCancel.setOnClickListener(v -> finish());

        updateUi();
    }

    private void updateUi() {
        if (currentStepIndex >= STEPS.length) {
            finishWizard();
            return;
        }

        tvStepIndicator.setText(String.format("步骤 %d / %d", currentStepIndex + 1, STEPS.length));
        tvKeyPrompt.setText("请按下 " + STEP_NAMES[currentStepIndex]);
        tvCapturedInfo.setText("等待按键按下...");
        tvCapturedInfo.setBackgroundColor(0xFFEAF2FC);
        tvCapturedInfo.setTextColor(0xFF0055AA);
        isWaitingNext = false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (isWaitingNext) {
            return true;
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                return true;
            }
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_BACK && currentStepIndex == 0) {
                // 允许第一步按返回键退出向导
                return super.dispatchKeyEvent(event);
            }

            int currentAction = STEPS[currentStepIndex];
            draftBinding.bind(currentAction, keyCode);

            tvCapturedInfo.setText(String.format("已捕获: KeyCode %d (%s)", keyCode, KeyEvent.keyCodeToString(keyCode)));
            tvCapturedInfo.setBackgroundColor(0xFFE8F5E9);
            tvCapturedInfo.setTextColor(0xFF2E7D32);

            isWaitingNext = true;
            handler.postDelayed(this::nextStep, 600);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void nextStep() {
        // 捕获按键后会 postDelayed(600ms) 触发本方法；若这 600ms 内用户点了"跳过"，
        // 不清理挂起回调会导致本方法连续执行两次（最后一步会重复 finishWizard，
        // 造成 save() 与 reloadAsync() 各跑两遍）。
        handler.removeCallbacksAndMessages(null);
        currentStepIndex++;
        updateUi();
    }

    private void finishWizard() {
        draftBinding.save(this);
        // 主线程不能同步重载（跨进程 query 会阻塞），走异步重载
        KeydroidxClient.get(this).reloadAsync();
        Toast.makeText(this, "按键向导配置已保存！", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }
}
