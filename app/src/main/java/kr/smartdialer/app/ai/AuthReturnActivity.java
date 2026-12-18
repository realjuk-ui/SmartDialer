package kr.smartdialer.app.ai;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** A navigation-only browser entry; OAuth credentials are accepted only by loopback. */
public final class AuthReturnActivity extends Activity {
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        if(Intent.ACTION_VIEW.equals(getIntent().getAction())&&AuthCompletion.RETURN_URI.equals(getIntent().getDataString())){
            startActivity(new Intent(this,kr.smartdialer.app.FeaturesActivity.class).putExtra("section","summary").putExtra("auth_return",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }
        finish();
    }
}
