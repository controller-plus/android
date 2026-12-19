package controller.plus;

import android.app.Activity;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.Bundle;

/** Toggles this test package's own mail receiver; modern Android restricts shell toggles. */
public class ReportMailSetupActivity extends Activity {
  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    getPackageManager().setComponentEnabledSetting(new ComponentName(this, ReportMailActivity.class),
      getIntent().getBooleanExtra("enabled", false) ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    finish();
  }
}
