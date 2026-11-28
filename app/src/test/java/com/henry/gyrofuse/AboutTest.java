package com.henry.gyrofuse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Looper;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AboutTest {

    private static final String URL = "https://space.bilibili.com/17908878";

    @Test
    public void aboutTextHasClaudeCodeAndBilibiliLink() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        CharSequence text = a.buildAboutText();
        String s = text.toString();
        assertTrue(s.contains("作者：Henry × Claude Code × DeepSeek"));
        assertTrue(s.contains("B站主页：" + URL));
        assertFalse(s.contains("Android-Gyroscope-MC"));
        assertFalse(s.contains("[[BILIBILI]]"));

        int start = s.indexOf(URL);
        Spanned sp = (Spanned) text;
        assertEquals(1, sp.getSpans(start, start + URL.length(), ClickableSpan.class).length);
        assertTrue(sp.getSpans(start, start + URL.length(), UnderlineSpan.class).length >= 1);
        assertTrue(sp.getSpans(start, start + URL.length(), ForegroundColorSpan.class).length >= 1);
    }

    @Test
    public void clickingBilibiliLinkCopiesIt() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        Spanned text = a.buildAboutText();
        String s = text.toString();
        int start = s.indexOf(URL);
        ClickableSpan[] links = text.getSpans(start, start + URL.length(), ClickableSpan.class);
        assertEquals(1, links.length);
        links[0].onClick(new View(a));

        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        assertNotNull(cm.getPrimaryClip());
        assertEquals(URL, cm.getPrimaryClip().getItemAt(0).getText().toString());
    }

    @Test
    public void aboutDialogShowsClickableLink() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        a.findViewById(R.id.btnAbout).performClick();
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(d);
        TextView msg = d.findViewById(android.R.id.message);
        assertNotNull(msg);
        assertTrue(msg.getText().toString().contains(URL));
        assertTrue(msg.getMovementMethod() instanceof LinkMovementMethod);
    }

    @Test
    public void licenseButtonOpensFullLicense() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        a.findViewById(R.id.btnAbout).performClick();
        AlertDialog about = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(about);
        about.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        AlertDialog license = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(license);
        TextView msg = license.findViewById(android.R.id.message);
        assertNotNull(msg);
        String s = msg.getText().toString();
        assertTrue(s.contains("保留所有权利"));
        assertTrue(s.contains("Apache License"));
    }

    @Test
    public void licenseAssetContainsThirdPartyLicenses() throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        try (InputStream in = a.getAssets().open("legal.txt")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            String s = new String(out.toByteArray(), StandardCharsets.UTF_8);
            assertTrue(s.contains("保留所有权利"));
            assertTrue(s.contains("MIT License"));
            assertTrue(s.contains("Apache License"));
        }
    }
}
