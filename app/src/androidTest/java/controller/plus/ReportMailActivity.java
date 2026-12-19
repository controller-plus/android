package controller.plus;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.InputStream;

/** Separate emulator mail process. Uses only platform classes and never sends mail. */
public class ReportMailActivity extends Activity {
  @Override @SuppressWarnings("deprecation") public void onCreate(Bundle state) {
    super.onCreate(state);
    Intent draft = getIntent();
    Uri uri = draft.getParcelableExtra(Intent.EXTRA_STREAM);
    boolean readable = false;
    if (uri != null && (draft.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
      try (InputStream stream = getContentResolver().openInputStream(uri)) {
        Bitmap image = BitmapFactory.decodeStream(stream);
        if (image != null) {
          readable = image.getWidth() > 0 && image.getHeight() > image.getWidth();
          image.recycle();
        }
      } catch (Exception ignored) { }
    }
    String[] to = draft.getStringArrayExtra(Intent.EXTRA_EMAIL);
    LinearLayout column = new LinearLayout(this);
    column.setOrientation(LinearLayout.VERTICAL);
    column.setBackgroundColor(Color.WHITE);
    TextView header = new TextView(this);
    header.setTextSize(15);
    header.setTextColor(Color.BLACK);
    header.setPadding(24,24,24,24);
    header.setText("QA mail draft\nTo: " + (to == null ? "" : TextUtils.join(", ", to))
      + "\nSubject: " + draft.getStringExtra(Intent.EXTRA_SUBJECT)
      + "\nAttachment readable: " + readable);
    column.addView(header);
    TextView words = new TextView(this);
    words.setTextSize(15);
    words.setTextColor(Color.BLACK);
    words.setPadding(24,24,24,24);
    words.setText(draft.getStringExtra(Intent.EXTRA_TEXT));
    ScrollView scroll = new ScrollView(this);
    scroll.addView(words);
    column.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    setContentView(column);
  }
}
