package com.monicapass.kmp.autofill;

import android.app.Activity;
import android.os.Bundle;
import android.os.Process;
import android.text.InputType;
import android.view.View;
import android.view.autofill.AutofillManager;
import android.widget.*;

/** Independent form in the test APK/UID. Only the shell can launch this isolated fixture. */
public final class SyntheticLoginFormActivity extends Activity {
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (!getPackageName().equals("com.monicapass.kmp.parityux.test") || Process.myUid()/100000 == 0) {
            finish(); return;
        }
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setFocusableInTouchMode(true);
        EditText user = new EditText(this), password = new EditText(this);
        user.setId(View.generateViewId()); password.setId(View.generateViewId());
        user.setSingleLine(true); password.setSingleLine(true);
        user.setHint("Synthetic username"); password.setHint("Synthetic password");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        user.setAutofillHints(View.AUTOFILL_HINT_USERNAME); password.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        Button request = new Button(this), check = new Button(this);
        request.setText("Request synthetic login"); check.setText("Check synthetic match");
        request.setAllCaps(false); check.setAllCaps(false);
        TextView status = new TextView(this);
        request.setOnClickListener(v -> { user.requestFocus(); getSystemService(AutofillManager.class).requestAutofill(user); });
        check.setOnClickListener(v -> status.setText(user.getText().toString().equals("first") &&
            password.getText().toString().equals("synthetic-value") ? "SYNTHETIC_MATCH_CONFIRMED" : "SYNTHETIC_MATCH_MISSING"));
        form.addView(user); form.addView(password); form.addView(request); form.addView(check); form.addView(status);
        setContentView(form); form.requestFocus();
    }
}
