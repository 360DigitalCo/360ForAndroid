package com.search360.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Handles ACTION_ASSIST on phones that launch an activity instead of a voice session: opens AURA. */
public class AuraAssistActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("open", "aura");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }
}
