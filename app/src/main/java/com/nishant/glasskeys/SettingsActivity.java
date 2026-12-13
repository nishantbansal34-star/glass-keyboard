package com.nishant.glasskeys;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

/** Setup + settings screen (also opened from the keyboard's gear icon). */
public class SettingsActivity extends Activity {
    private static final int REQ_PHOTO = 11, REQ_MIC = 12, REQ_BACKUP = 13, REQ_RESTORE = 14, REQ_SWIPES = 15,
            REQ_STICKER = 21, REQ_GIF = 22;

    private Prefs prefs;
    private float dp;
    private LinearLayout col;
    private ScrollView scroll;
    private View snippetsAnchor, businessAnchor, pricesAnchor, stickersAnchor;
    private LinearLayout mediaRow;
    private TextView mediaInfo;
    private TextView step1, step2, step3;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        Theme.initDynamic(this);
        dp = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(0xFF000000);
        getWindow().setNavigationBarColor(0xFF000000);
        build();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        String section = i == null ? null : i.getStringExtra("section");
        if ("mic".equals(section)) requestMic();
        if ("business".equals(section) && businessAnchor != null)
            scroll.post(() -> scroll.smoothScrollTo(0, businessAnchor.getTop()));
        if ("snippets".equals(section) && snippetsAnchor != null)
            scroll.post(() -> scroll.smoothScrollTo(0, snippetsAnchor.getTop()));
        if ("stickers".equals(section) && stickersAnchor != null)
            scroll.post(() -> scroll.smoothScrollTo(0, stickersAnchor.getTop()));
        if ("prices".equals(section) && pricesAnchor != null)
            scroll.post(() -> scroll.smoothScrollTo(0, pricesAnchor.getTop()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSteps();
        if (insights != null) renderInsights();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) refreshSteps(); // after the keyboard picker closes
    }

    // ------------------------------------------------------------------ UI building

    private void build() {
        scroll = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF000000, 0xFF000000, 0xFF0A0A0A});
        scroll.setBackground(bg);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * dp);
        col.setPadding(p, (int) (28 * dp), p, (int) (40 * dp));
        scroll.addView(col);
        setContentView(scroll);
        // Android 15+ draws apps edge-to-edge: keep the settings clear of the status and navigation bars
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            final int top0 = (int) (28 * dp), bot0 = (int) (40 * dp), side = p;
            scroll.setOnApplyWindowInsetsListener((v, ins) -> {
                android.graphics.Insets b = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                col.setPadding(side + b.left, top0 + b.top, side + b.right, bot0 + b.bottom);
                return ins;
            });
        }

        TextView title = text("Glass Keys", 30, true);
        col.addView(title);
        TextView sub = text("Your private liquid-glass keyboard. It has no internet permission, so nothing you type can leave your phone.", 14, false);
        sub.setAlpha(0.75f);
        sub.setPadding(0, (int) (4 * dp), 0, (int) (12 * dp));
        col.addView(sub);

        // --- Setup
        LinearLayout setup = card("Set up");
        step1 = text("", 15, false);
        setup.addView(step1);
        setup.addView(button("1 · Turn on Glass Keys", v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));
        step2 = text("", 15, false);
        setup.addView(step2);
        setup.addView(button("2 · Switch to Glass Keys", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.showInputMethodPicker();
        }));
        step3 = text("", 15, false);
        setup.addView(step3);
        setup.addView(button("3 · Allow microphone (voice typing)", v -> requestMic()));
        EditText test = new EditText(this);
        test.setHint("Try typing here…");
        test.setHintTextColor(0x99FFFFFF);
        test.setTextColor(Color.WHITE);
        test.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        test.setBackground(pill(0x26FFFFFF, 12));
        test.setPadding((int) (14 * dp), (int) (12 * dp), (int) (14 * dp), (int) (12 * dp));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = (int) (10 * dp);
        setup.addView(test, tlp);

        // --- Business
        LinearLayout biz = card("Business");
        businessAnchor = biz;
        TextView bh = text("Used by the ₹ Business button: payment requests, payment QR codes and your shop-hours reply. Shortcuts: ;pay 1250  ·  ;qr  ·  ;hours", 13, false);
        bh.setAlpha(0.7f);
        biz.addView(bh);
        biz.addView(bizField("Business name (e.g. NRRL)", "bizName", false));
        biz.addView(bizField("UPI ID (e.g. nrrl@okaxis)", "bizUpi", false));
        biz.addView(bizField("Phone / WhatsApp number", "bizPhone", false));
        biz.addView(bizField("Shop address", "bizAddress", true));
        biz.addView(bizField("Usual delivery reply (used when a customer asks \"kab tak aayega?\")", "bizDelivery", true));
        biz.addView(bizField("Google Maps link (optional)", "bizMaps", false));
        LinearLayout times = new LinearLayout(this);
        EditText op = bizField("Opens (10:00)", "bizOpen", false);
        EditText cl = bizField("Closes (20:00)", "bizClose", false);
        if (op.getText().length() == 0) op.setText("10:00");
        if (cl.getText().length() == 0) cl.setText("20:00");
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
        half.rightMargin = (int) (6 * dp);
        times.addView(op, half);
        times.addView(cl, new LinearLayout.LayoutParams(0, -2, 1));
        biz.addView(times);
        biz.addView(label("Closed on  ·  tap to toggle"));
        LinearLayout days = new LinearLayout(this);
        String[] dn = {"S", "M", "T", "W", "T", "F", "S"};
        int[] dow = {1, 2, 3, 4, 5, 6, 7};
        for (int i = 0; i < 7; i++) {
            final String d = String.valueOf(dow[i]);
            TextView t = text(dn[i], 15, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, (int) (10 * dp), 0, (int) (10 * dp));
            Runnable paint = () -> t.setBackground(pill(prefs.str("bizClosed", "1").contains(d) ? 0x99E0457B : 0x1AFFFFFF, 12));
            paint.run();
            t.setOnClickListener(v -> {
                String c = prefs.str("bizClosed", "1");
                prefs.setStr("bizClosed", c.contains(d) ? c.replace(d, "") : c + d);
                paint.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = (int) (5 * dp);
            days.addView(t, lp);
        }
        biz.addView(days);

        // --- Price list
        LinearLayout pc = card("Price list");
        pricesAnchor = pc;
        TextView ph = text("Your products and rates. In the keyboard: ₹ Business → Price list & order. Send the whole list, one item's price, or tap items to build an order with a total (then request the payment). Shortcut: ;price", 13, false);
        ph.setAlpha(0.7f);
        pc.addView(ph);
        LinearLayout plist = new LinearLayout(this);
        plist.setOrientation(LinearLayout.VERTICAL);
        pc.addView(plist);
        renderProducts(plist);
        EditText pn = field("Item (e.g. Foil balloons, gold)", false);
        LinearLayout prow = new LinearLayout(this);
        EditText pp = field("Price ₹", false);
        pp.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText pu = field("Per (pack of 50, kg, pc…)", false);
        LinearLayout.LayoutParams ph1 = new LinearLayout.LayoutParams(0, -2, 1);
        ph1.rightMargin = (int) (6 * dp);
        ph1.topMargin = (int) (8 * dp);
        LinearLayout.LayoutParams ph2 = new LinearLayout.LayoutParams(0, -2, 1.4f);
        ph2.topMargin = (int) (8 * dp);
        prow.addView(pp, ph1);
        prow.addView(pu, ph2);
        pc.addView(pn);
        pc.addView(prow);
        pc.addView(button("Add item", v -> {
            String n = pn.getText().toString().trim();
            double price;
            try { price = Double.parseDouble(pp.getText().toString().trim().replace(",", "")); } catch (Exception e) { toast("Enter a price"); return; }
            if (n.isEmpty()) { toast("Enter the item name"); return; }
            List<Prefs.Product> l = prefs.products();
            l.add(new Prefs.Product(n, price, pu.getText().toString().trim()));
            prefs.saveProducts(l);
            pn.setText(""); pp.setText(""); pu.setText("");
            renderProducts(plist);
            toast("Added");
        }));

        // --- Orders
        LinearLayout oc = card("Orders");
        TextView oh = text("Every order you send from Price list & order is saved here. In the keyboard: ₹ Business → Orders — tap ₹ to mark paid, ✓ for delivered, \"Day summary\" sends today's totals. Tap an order here to add the customer's name.", 13, false);
        oh.setAlpha(0.7f);
        oc.addView(oh);
        LinearLayout olist = new LinearLayout(this);
        olist.setOrientation(LinearLayout.VERTICAL);
        oc.addView(olist);
        renderOrders(olist);

        // --- Languages
        LinearLayout lg = card("Languages");
        TextView lh = text("Adds a 🌐 key next to space. Tap it to switch:\n• English\n• Hinglish → हिंदी — type \"aap kaise ho\" in English letters and get आप कैसे हो. Space puts in the top Hindi word; tap the English word in the bar to keep it as typed. It remembers your choices.\n• हिंदी — Hindi keys. Hold a letter for its other forms (क → ख, ग → घ…); shift shows the full vowels and rarer letters. A vowel sign at the start of a word becomes the full vowel (ा → आ).\nHold 🌐 to switch to another keyboard app. Voice typing uses Hindi while a Hindi mode is on.", 13, false);
        lh.setAlpha(0.75f);
        lg.addView(lh);
        lg.addView(toggle("Hindi (globe key)", "hindi", true));

        // --- Theme pack (kept separate from the clean Liquid Glass options)
        LinearLayout packCard = card("Theme pack");
        TextView packHelp = text("Liquid Glass is the clean look. Shadow Realm is a dark-fantasy pack with violet flame keys and a typing level that grows as you write. Still is quiet and text-first: plain letters on pure black, no glass or glow — made to match the Still launcher. Soft Glass has rounded graphite glass keys over your blurred wallpaper colours, a blue action key and a red delete key.", 13, false);
        packHelp.setAlpha(0.7f);
        packCard.addView(packHelp);
        packCard.addView(choice(new String[]{"Liquid Glass", "Shadow Realm", "Still", "Soft Glass"}, new String[]{"0", "1", "2", "3"},
                String.valueOf(prefs.pack()), v -> prefs.setInt("pack", Integer.parseInt(v))));

        // --- Look
        LinearLayout look = card("Liquid Glass look");
        look.addView(label("Accent colour"));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        hs.addView(chips);
        for (int i = 0; i < Theme.ALL.length; i++) {
            final int idx = i;
            Theme t = Theme.ALL[i];
            TextView chip = text(t.name, 14, true);
            chip.setTextColor(t.text);
            chip.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{t.blobs[0], t.base, t.blobs[1]});
            g.setCornerRadius(16 * dp);
            g.setStroke((int) (2 * dp), prefs.theme() == i ? Color.WHITE : 0x40FFFFFF);
            chip.setBackground(g);
            chip.setPadding((int) (18 * dp), (int) (22 * dp), (int) (18 * dp), (int) (22 * dp));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = (int) (8 * dp);
            chip.setOnClickListener(v -> { prefs.setTheme(idx); recreate(); });
            chips.addView(chip, lp);
        }
        look.addView(hs);

        look.addView(label("Glass style"));
        look.addView(choice(new String[]{"Immersive", "Premium dark", "Bright jelly"}, new String[]{"2", "1", "0"},
                prefs.immersive() ? "2" : prefs.darkGlass() ? "1" : "0", v -> {
                    prefs.setBool("immersive", v.equals("2"));
                    prefs.setBool("darkglass", !v.equals("0"));
                }));
        look.addView(label("Background"));
        look.addView(choice(BuildConfig.PLAY ? new String[]{"Wallpaper", "Graphite", "Bloom", "My photo"} : new String[]{"Wallpaper", "Real wallpaper", "Graphite", "Bloom", "My photo"},
                BuildConfig.PLAY ? new String[]{"4", "3", "1", "2"} : new String[]{"4", "5", "3", "1", "2"},
                String.valueOf(prefs.bgMode()), v -> {
                    if (v.equals("2") && !new File(getFilesDir(), "backdrop.jpg").exists()) { pickPhoto(); return; }
                    prefs.setInt("bgmode", Integer.parseInt(v));
                }));
        if (!BuildConfig.PLAY && !GlassIME.canReadWallpaper(this)) {
            TextView wh = text("To see your real wallpaper through the glass, Android needs \"All files access\" for Glass Keys (used only to read the wallpaper; the app has no internet). Without it, the glass uses your wallpaper's colours.", 13, false);
            wh.setAlpha(0.7f);
            look.addView(wh);
            look.addView(button("Allow wallpaper access", v -> {
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        Intent it = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()));
                        startActivity(it);
                    } else requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 21);
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                }
                prefs.setInt("bgmode", 5);
            }));
        }
        look.addView(button("Choose a photo from gallery", v -> pickPhoto()));
        look.addView(label("Photo softness"));
        SeekBar blur = new SeekBar(this);
        blur.setMax(8);
        blur.setProgress(prefs.photoBlur());
        blur.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) { prefs.setInt("photoblur", v); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        look.addView(blur);
        look.addView(label("Photo dimming"));
        SeekBar dim = new SeekBar(this);
        dim.setMax(90);
        dim.setProgress(prefs.photoDim());
        dim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) { prefs.setInt("photodim", v); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        look.addView(dim);
        look.addView(toggle("Always show capital letters on keys", "capslabels2", false));

        look.addView(toggle("Live blur of the app behind (experimental, Android 12+)", "liveblur", false));
        if (prefs.bool("liveblurUnsupported", false)) {
            TextView n = text("Your phone draws the keyboard window full-height, so live blur is skipped to avoid blurring your whole screen. The frosted look is used instead.", 12, false);
            n.setAlpha(0.6f);
            look.addView(n);
        }
        look.addView(toggle("Liquid droplet preview when a key is pressed", "keypopup", true));
        look.addView(toggle("Liquid motion: flowing background, light that follows your finger, springy keys", "ripple", true));
        look.addView(label("Letters on the keys"));
        look.addView(choice(new String[]{"Theme", "Light", "Medium", "Bold", "Narrow", "Serif", "Mono", "Playful"},
                new String[]{"0", "1", "2", "3", "4", "5", "6", "7"}, String.valueOf(prefs.integer("keyfont", 0)), v -> prefs.setInt("keyfont", Integer.parseInt(v))));
        look.addView(label("Key height (or tap ⤢ in the keyboard's toolbar and drag)"));
        SeekBar sb = new SeekBar(this);
        sb.setMax(30);
        sb.setProgress(Math.max(0, Math.min(30, prefs.keyHeightDp() - 40)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) { prefs.setInt("keyheight", 40 + v); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        look.addView(sb);

        // --- Typing
        LinearLayout typing = card("Typing");
        typing.addView(toggle("Swipe typing (glide across letters)", "glide", true));
        typing.addView(toggle("Show the swipe trail", "trail", true));
        typing.addView(toggle("Show saved passwords, addresses and OTP codes in the suggestion bar (Android 11+, from your password manager)", "autofill", true));
        typing.addView(toggle("Hold the space bar for trackpad mode (move the cursor freely; second finger selects). Off = hold space to switch keyboards", "trackpad", true));
        typing.addView(toggle("Fix the previous swiped word when the next word makes it clearer", "swiperetro", true));
        typing.addView(toggle("Record my swipes to tune accuracy (stays on this phone until you export it)", "swiperec", false));
        java.io.File rec = new java.io.File(getFilesDir(), "swipes.jsonl");
        int recN = 0;
        if (rec.exists()) {
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(rec))) { while (br.readLine() != null) recN++; } catch (Exception ignored) { }
        }
        TextView rh = text(recN == 0 ? "No swipes recorded yet." : recN + " swipes recorded. Export the file and send it to tune swipe typing to how you swipe.", 13, false);
        rh.setAlpha(0.7f);
        typing.addView(rh);
        if (recN > 0) {
            typing.addView(button("Export swipe recordings", v -> {
                Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                it.addCategory(Intent.CATEGORY_OPENABLE);
                it.setType("text/plain");
                it.putExtra(Intent.EXTRA_TITLE, "glasskeys-swipes-" + new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ENGLISH).format(new java.util.Date()) + ".txt");
                try { startActivityForResult(it, REQ_SWIPES); } catch (Exception e) { toast("No file app found"); }
            }));
            typing.addView(button("Delete swipe recordings", v -> { rec.delete(); toast("Recordings deleted"); recreate(); }));
        }
        typing.addView(button("Reset swipe & tap calibration", v -> { prefs.setStr("swipeoffsets", ""); prefs.setStr("tapoffsets", ""); prefs.setBool("swipereset", true); toast("Swipe calibration reset"); }));
        typing.addView(toggle("Word suggestions & next-word prediction", "suggest", true));
        typing.addView(toggle("Autocorrect (backspace right after undoes it)", "autocorrect", true));
        typing.addView(toggle("Capitalise the first letter of sentences", "autocaps", true));
        typing.addView(toggle("Double-tap space for a full stop", "dblspace", true));
        typing.addView(toggle("Always-visible number row", "numrow", false));
        typing.addView(toggle("English + Hinglish together: words like kal, theek, bhejdo, chahiye are understood in English mode — never \"corrected\", and they get suggestions and swipe", "mixhinglish", true));
        typing.addView(label("Hold a key this long for its accents and numbers (longer = fewer accidental ones)"));
        typing.addView(choice(new String[]{"Short", "Normal", "Long", "Very long"}, new String[]{"250", "330", "450", "600"},
                String.valueOf(prefs.integer("longpress", 330)), v -> prefs.setInt("longpress", Integer.parseInt(v))));
        typing.addView(toggle("Comma key next to the space bar (hold it for ! ? ; : and quotes)", "commakey", true));
        typing.addView(toggle("Learn words I type (off = always incognito)", "learn", true));
        Switch names = toggle("Suggest names from my contacts (read on this phone only, never shared)", "contactnames", false);
        names.setOnCheckedChangeListener((b, on) -> {
            prefs.setBool("contactnames", on);
            if (on && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQ_CONTACTS);
        });
        typing.addView(names);
        typing.addView(label("Clear clipboard history (pinned items are always kept)"));
        typing.addView(choice(new String[]{"Never", "After 1 hour", "After 1 day", "After 1 week"}, new String[]{"0", "1", "24", "168"},
                String.valueOf(prefs.clipExpiryHours()), v -> prefs.setInt("clipexpire", Integer.parseInt(v))));
        typing.addView(toggle("Incognito now — don't learn or keep clipboard history (also: hold the ✦ orb in the keyboard)", "incognito", false));
        typing.addView(button("Forget all learned words", v -> { prefs.clearLearned(); toast("Learned words cleared"); if (insights != null) renderInsights(); }));

        buildInsights();

        LinearLayout fb = card("Feel & sound");
        fb.addView(toggle("Vibrate on key press", "haptics", true));
        fb.addView(toggle("Sound on key press", "sound", false));
        fb.addView(toggle("Theme sounds: a glass tick for Liquid Glass, a low thock for Shadow Realm, a muted click for Still, a soft pop for Soft Glass (off = Android's click)", "themesound", true));
        fb.addView(toggle("A little confetti when you type \"happy birthday\", \"congratulations\" or \"mubarak\" (once a day)", "celebrate", true));

        LinearLayout voice = card("Voice typing language");
        voice.addView(choice(new String[]{"English (India)", "Hindi", "English (US)"}, new String[]{"en-IN", "hi-IN", "en-US"},
                prefs.voiceLang(), v -> prefs.setStr("voicelang", v)));
        voice.addView(toggle("Voice typing keeps listening until you tap stop. Say \"comma\", \"full stop\", \"question mark\", \"new line\" for punctuation, or \"delete that\" to remove the last phrase.\nUse on-device speech only (works offline; download the language in Google app → Settings → Voice → Offline speech recognition)", "voiceoffline", false));

        LinearLayout calc = card("Calculator GST rate");
        calc.addView(choice(new String[]{"5%", "12%", "18%", "28%"}, new String[]{"5", "12", "18", "28"},
                String.valueOf(prefs.gstRate()), v -> prefs.setInt("gst", Integer.parseInt(v))));

        // --- Snippets
        // --- My words
        LinearLayout mw = card("My words");
        TextView mwh = text("Words the keyboard should always know and never change — brand names, product names, people, Hinglish. Written exactly as you add them (e.g. NRRL, Orbé, pincode).", 13, false);
        mwh.setAlpha(0.7f);
        mw.addView(mwh);
        LinearLayout mwList = new LinearLayout(this);
        mwList.setOrientation(LinearLayout.VERTICAL);
        mw.addView(mwList);
        renderUserWords(mwList);
        EditText mwIn = field("Add a word", false);
        mw.addView(mwIn);
        mw.addView(button("Add word", v -> {
            String w = mwIn.getText().toString().trim();
            if (w.isEmpty() || w.contains(" ")) { toast("Enter one word"); return; }
            java.util.List<String> l = prefs.userWords();
            for (String x : l) if (x.equalsIgnoreCase(w)) { toast("Already added"); return; }
            l.add(w);
            prefs.saveUserWords(l);
            mwIn.setText("");
            renderUserWords(mwList);
            toast("Added “" + w + "”");
        }));

        LinearLayout sn = card("Quick text (snippets)");
        snippetsAnchor = sn;
        TextView help = text("Tap one in the keyboard's ⚡ panel, or type its shortcut followed by space, e.g. ;upi", 13, false);
        help.setAlpha(0.7f);
        sn.addView(help);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sn.addView(list);
        renderSnippets(list);

        EditText t1 = field("Title (e.g. Bank details)", false);
        EditText t2 = field("Text to insert", true);
        EditText t3 = field("Shortcut (optional, e.g. ;bank)", false);
        sn.addView(t1); sn.addView(t2); sn.addView(t3);
        sn.addView(button("Add quick text", v -> {
            String a = t1.getText().toString().trim(), bb = t2.getText().toString(), c = t3.getText().toString().trim();
            if (bb.trim().isEmpty()) { toast("Write the text to insert"); return; }
            if (a.isEmpty()) a = bb.length() > 20 ? bb.substring(0, 20) + "…" : bb;
            List<Prefs.Snippet> l = prefs.snippets();
            l.add(0, new Prefs.Snippet(a, bb, c));
            prefs.saveSnippets(l);
            t1.setText(""); t2.setText(""); t3.setText("");
            renderSnippets(list);
            toast("Added");
        }));

        // --- My stickers & GIFs
        LinearLayout st = card("My stickers & GIFs");
        stickersAnchor = st;
        TextView sth = text("Pick photos and the phone cuts out the person or product and makes a sticker with a white border — on the phone, nothing is uploaded. Add GIFs you've saved too. Send them from the keyboard: tap ☺ in the toolbar. Tap one here to remove it.", 13, false);
        sth.setAlpha(0.7f);
        st.addView(sth);
        st.addView(button("Make stickers from photos", v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try { startActivityForResult(Intent.createChooser(i, "Pick photos"), REQ_STICKER); } catch (Exception e) { toast("No photo picker found"); }
        }));
        st.addView(button("Add GIFs", v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/gif");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try { startActivityForResult(Intent.createChooser(i, "Pick GIFs"), REQ_GIF); } catch (Exception e) { toast("No file picker found"); }
        }));
        mediaInfo = text("", 13, false);
        mediaInfo.setAlpha(0.7f);
        st.addView(mediaInfo);
        android.widget.HorizontalScrollView mhs = new android.widget.HorizontalScrollView(this);
        mhs.setHorizontalScrollBarEnabled(false);
        mediaRow = new LinearLayout(this);
        mhs.addView(mediaRow);
        st.addView(mhs);
        renderMedia();

        // --- Updates (the keyboard has no internet, so the check happens in your browser)
        LinearLayout up = card("Updates");
        TextView uh = text("You have build " + BuildConfig.VERSION_CODE + ". Glass Keys has no internet access, so it can't download updates by itself — this opens the download page in your browser. If the newest build number is higher, download the .apk and open it to update (your words and settings stay).", 13, false);
        uh.setAlpha(0.7f);
        up.addView(uh);
        up.addView(button("Check for a new version", v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/nishantbansal34-star/glass-keyboard/releases/latest")));
            } catch (Exception e) { toast("No browser found"); }
        }));
        TextView dh = text("Words and shortcuts you saved in Android's personal dictionary (Settings → System → Languages → Personal dictionary) work here too — e.g. a shortcut \"omw\" for \"On my way\" expands when you press space.", 13, false);
        dh.setAlpha(0.7f);
        up.addView(dh);

        // --- Backup
        LinearLayout bk = card("Backup & restore");
        TextView bkh = text("Saves everything Glass Keys has learned and all your settings — words, phrases, Hinglish choices, quick text, price list, business details, pinned clips — to one file you keep (Drive, WhatsApp to yourself, a pen drive). Restore it after a reset or on a new phone. Your background photo isn't included.", 13, false);
        bkh.setAlpha(0.7f);
        bk.addView(bkh);
        bk.addView(button("Back up to a file", v -> {
            Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("application/json");
            String d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
            it.putExtra(Intent.EXTRA_TITLE, "glasskeys-backup-" + d + ".json");
            try { startActivityForResult(it, REQ_BACKUP); } catch (Exception e) { toast("No file app found"); }
        }));
        bk.addView(button("Restore from a file", v -> {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            try { startActivityForResult(it, REQ_RESTORE); } catch (Exception e) { toast("No file app found"); }
        }));

        LinearLayout tips = card("Gestures");
        tips.addView(text("• Swipe across letters to type a whole word — no lifting\n• Slide on the space bar to move the cursor\n• Slide left from backspace to delete whole words\n• Hold backspace: deletes letters, then words\n• Hold a key for accents & symbols (hold ₹ for $ € £)\n• Hold the space bar for trackpad mode — drag to move the cursor anywhere, add a second finger to select (hold 🌐 to switch keyboards)\n• Double-tap shift for CAPS LOCK\n• Type 250*12= and tap the answer in the bar\n• Copied text shows up as a paste chip for a minute — with one-tap actions for phone numbers, GSTINs, pincodes, UPI IDs and amounts\n• ;pay 1250 + space types a UPI payment request · ;qr sends a payment QR · ;hours sends your shop timings · ;price sends your price list\n• Tap 🌐 to switch English / Hinglish → हिंदी / हिंदी keys\n• Emoji panel → 🔍 to search emoji by word (happy, party, paisa…)\n• Hold the ✦ orb for incognito", 14, false));
    }

    private EditText bizField(String hint, String key, boolean multi) {
        EditText e = field(hint, multi);
        e.setText(prefs.str(key, ""));
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable ed) { prefs.setStr(key, ed.toString()); }
        });
        return e;
    }

    private void pickPhoto() {
        Intent it = new Intent(Intent.ACTION_GET_CONTENT);
        it.setType("image/*");
        startActivityForResult(it, REQ_PHOTO);
    }

    // ------------------------------------------------------------------ Your typing (insights)

    private LinearLayout insights;

    private void buildInsights() {
        insights = card("Your typing");
        renderInsights();
    }

    private static List<java.util.Map.Entry<String, Integer>> sorted(java.util.Map<String, Integer> m) {
        List<java.util.Map.Entry<String, Integer>> l = new java.util.ArrayList<>(m.entrySet());
        l.sort((x, y) -> y.getValue() - x.getValue());
        return l;
    }

    private void renderInsights() {
        while (insights.getChildCount() > 1) insights.removeViewAt(1);
        java.util.Map<String, Integer> learned = prefs.learned(), bi = prefs.bigrams(), tri = prefs.trigrams();
        java.util.Map<String, String> forms = prefs.caseForms();
        int total = 0;
        for (int v : learned.values()) total += v;
        TextView sum = text(learned.size() + " different words learned · " + total + " words analysed. "
                + "It all stays on this phone and shapes your suggestions, autocorrect and swipe typing.", 13, false);
        sum.setAlpha(0.75f);
        insights.addView(sum);
        if (learned.isEmpty()) {
            TextView e = text("Start typing and your most-used words and phrases will appear here.", 14, false);
            e.setPadding(0, (int) (8 * dp), 0, 0);
            insights.addView(e);
            return;
        }

        java.util.Set<String> nc = prefs.noCorrect();
        if (!nc.isEmpty()) {
            insights.addView(label("Never autocorrected (you undid these)  ·  tap to allow again"));
            LinearLayout ncRow = new LinearLayout(this);
            ncRow.setOrientation(LinearLayout.VERTICAL);
            StringBuilder sb = new StringBuilder();
            for (String w : nc) { if (sb.length() > 0) sb.append("  ·  "); sb.append(w); }
            TextView t = text(sb.toString(), 14, false);
            t.setAlpha(0.85f);
            t.setOnClickListener(v -> {
                prefs.saveNoCorrect(new java.util.HashSet<>());
                prefs.markLearnEdited();
                toast("Autocorrect can fix these words again");
                renderInsights();
            });
            insights.addView(t);
        }
        insights.addView(label("Most-used words  ·  tap one to forget it"));
        List<java.util.Map.Entry<String, Integer>> top = sorted(learned);
        LinearLayout row = null;
        float rowW = 0, maxW = getResources().getDisplayMetrics().widthPixels - 72 * dp;
        for (int i = 0; i < Math.min(30, top.size()); i++) {
            String w = top.get(i).getKey();
            String shown = forms.containsKey(w) ? forms.get(w) : w;
            TextView chip = text(shown + "  " + top.get(i).getValue(), 14, false);
            chip.setBackground(pill(0x1FFFFFFF, 14));
            chip.setPadding((int) (12 * dp), (int) (7 * dp), (int) (12 * dp), (int) (7 * dp));
            chip.setOnClickListener(v -> confirmForget(w, shown));
            chip.measure(0, 0);
            float cw = chip.getMeasuredWidth() + 8 * dp;
            if (row == null || rowW + cw > maxW) {
                row = new LinearLayout(this);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
                rl.bottomMargin = (int) (8 * dp);
                insights.addView(row, rl);
                rowW = 0;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = (int) (8 * dp);
            row.addView(chip, lp);
            rowW += cw;
        }

        StringBuilder starts = new StringBuilder();
        int n = 0;
        for (java.util.Map.Entry<String, Integer> e : sorted(bi)) {
            if (!e.getKey().startsWith(Dictionary.START + " ") || e.getValue() < 2) continue;
            String w = e.getKey().substring(2);
            w = forms.containsKey(w) ? forms.get(w) : Character.toUpperCase(w.charAt(0)) + w.substring(1);
            if (n++ > 0) starts.append("  ·  ");
            starts.append(w);
            if (n >= 6) break;
        }
        if (n > 0) {
            insights.addView(label("How you usually start messages"));
            insights.addView(text(starts.toString(), 15, false));
        }

        StringBuilder ph = new StringBuilder();
        n = 0;
        for (java.util.Map.Entry<String, Integer> e : sorted(tri)) {
            if (e.getValue() < 2 || e.getKey().startsWith(Dictionary.START)) continue;
            if (n++ > 0) ph.append("\n");
            ph.append("“").append(e.getKey().replace(Dictionary.START + " ", "")).append("”  ×").append(e.getValue());
            if (n >= 8) break;
        }
        if (n > 0) {
            insights.addView(label("Your favourite phrases (it finishes these for you)"));
            insights.addView(text(ph.toString(), 15, false));
        }
    }

    private void confirmForget(String w, String shown) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Forget “" + shown + "”?")
                .setMessage("It won't be suggested from your typing any more (you can still type it).")
                .setPositiveButton("Forget", (d, x) -> {
                    java.util.Map<String, Integer> l = prefs.learned(), bi = prefs.bigrams(), tri = prefs.trigrams();
                    java.util.Map<String, String> f = prefs.caseForms();
                    l.remove(w);
                    f.remove(w);
                    bi.keySet().removeIf(k -> k.endsWith(" " + w) || k.startsWith(w + " "));
                    tri.keySet().removeIf(k -> (" " + k + " ").contains(" " + w + " "));
                    prefs.saveLearned(l); prefs.saveBigrams(bi); prefs.saveTrigrams(tri); prefs.saveCaseForms(f);
                    prefs.markLearnEdited();
                    renderInsights();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void renderSnippets(LinearLayout list) {
        list.removeAllViews();
        List<Prefs.Snippet> l = prefs.snippets();
        for (int i = 0; i < l.size(); i++) {
            final int idx = i;
            Prefs.Snippet s = l.get(i);
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setBackground(pill(0x1AFFFFFF, 12));
            r.setPadding((int) (12 * dp), (int) (8 * dp), (int) (6 * dp), (int) (8 * dp));
            TextView tv = text(s.title + (s.shortcut.isEmpty() ? "" : "   " + s.shortcut) + "\n" + s.text, 14, false);
            tv.setMaxLines(4);
            r.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
            Button edit = smallButton("Edit");
            edit.setOnClickListener(v -> editSnippet(idx, list));
            r.addView(edit);
            Button del = smallButton("✕");
            del.setOnClickListener(v -> {
                List<Prefs.Snippet> cur = prefs.snippets();
                if (idx < cur.size()) cur.remove(idx);
                prefs.saveSnippets(cur);
                renderSnippets(list);
            });
            r.addView(del);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = (int) (8 * dp);
            list.addView(r, lp);
        }
    }

    private void renderProducts(LinearLayout list) {
        list.removeAllViews();
        List<Prefs.Product> l = prefs.products();
        for (int i = 0; i < l.size(); i++) {
            final int idx = i;
            Prefs.Product p = l.get(i);
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setBackground(pill(0x1AFFFFFF, 12));
            r.setPadding((int) (12 * dp), (int) (8 * dp), (int) (6 * dp), (int) (8 * dp));
            TextView tv = text(p.name + "\n₹" + Calc.format(p.price, true) + (p.unit.isEmpty() ? "" : " / " + p.unit), 14, false);
            r.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
            Button up = smallButton("↑");
            up.setOnClickListener(v -> {
                List<Prefs.Product> cur = prefs.products();
                if (idx > 0 && idx < cur.size()) { cur.add(idx - 1, cur.remove(idx)); prefs.saveProducts(cur); renderProducts(list); }
            });
            r.addView(up);
            Button edit = smallButton("Edit");
            edit.setOnClickListener(v -> editProduct(idx, list));
            r.addView(edit);
            Button del = smallButton("✕");
            del.setOnClickListener(v -> {
                List<Prefs.Product> cur = prefs.products();
                if (idx < cur.size()) cur.remove(idx);
                prefs.saveProducts(cur);
                renderProducts(list);
            });
            r.addView(del);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = (int) (8 * dp);
            list.addView(r, lp);
        }
    }

    private void editProduct(int idx, LinearLayout list) {
        List<Prefs.Product> cur = prefs.products();
        if (idx >= cur.size()) return;
        Prefs.Product p = cur.get(idx);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * dp), (int) (8 * dp), (int) (20 * dp), 0);
        EditText a = new EditText(this); a.setText(p.name); a.setHint("Item");
        EditText b = new EditText(this); b.setText(Calc.format(p.price, false)); b.setHint("Price ₹");
        b.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText c = new EditText(this); c.setText(p.unit); c.setHint("Per (pack, kg, pc…)");
        box.addView(a); box.addView(b); box.addView(c);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Edit item")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    List<Prefs.Product> l = prefs.products();
                    double price;
                    try { price = Double.parseDouble(b.getText().toString().trim().replace(",", "")); } catch (Exception e) { toast("Enter a price"); return; }
                    if (idx < l.size()) {
                        l.set(idx, new Prefs.Product(a.getText().toString().trim(), price, c.getText().toString().trim()));
                        prefs.saveProducts(l);
                        renderProducts(list);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void editSnippet(int idx, LinearLayout list) {
        List<Prefs.Snippet> cur = prefs.snippets();
        if (idx >= cur.size()) return;
        Prefs.Snippet s = cur.get(idx);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * dp), (int) (8 * dp), (int) (20 * dp), 0);
        EditText a = new EditText(this); a.setText(s.title); a.setHint("Title");
        EditText b = new EditText(this); b.setText(s.text); b.setHint("Text");
        b.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText c = new EditText(this); c.setText(s.shortcut); c.setHint("Shortcut e.g. ;upi");
        box.addView(a); box.addView(b); box.addView(c);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Edit quick text")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    List<Prefs.Snippet> l = prefs.snippets();
                    if (idx < l.size()) {
                        l.set(idx, new Prefs.Snippet(a.getText().toString(), b.getText().toString(), c.getText().toString().trim()));
                        prefs.saveSnippets(l);
                        renderSnippets(list);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------------ setup status

    private void refreshSteps() {
        if (step1 == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        boolean enabled = false;
        for (InputMethodInfo i : imm.getEnabledInputMethodList())
            if (i.getPackageName().equals(getPackageName())) enabled = true;
        String cur = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = cur != null && cur.startsWith(getPackageName());
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        step1.setText(enabled ? "✓ Turned on" : "Turn on Glass Keys in your phone's keyboard list:");
        step2.setText(selected ? "✓ Glass Keys is your keyboard" : "Then make it your active keyboard:");
        step3.setText(mic ? "✓ Voice typing allowed" : "Optional, for the 🎤 button:");
    }

    private void requestMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        else toast("Microphone already allowed");
    }

    private static final int REQ_CONTACTS = 77;

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_CONTACTS && (res.length == 0 || res[0] != PackageManager.PERMISSION_GRANTED)) {
            prefs.setBool("contactnames", false);
            toast("Contact names stay off — Glass Keys can't read contacts without permission");
        }
        refreshSteps();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if ((req == REQ_STICKER || req == REQ_GIF) && res == RESULT_OK && data != null) {
            final java.util.List<android.net.Uri> uris = new java.util.ArrayList<>();
            if (data.getClipData() != null) for (int k = 0; k < data.getClipData().getItemCount(); k++) uris.add(data.getClipData().getItemAt(k).getUri());
            else if (data.getData() != null) uris.add(data.getData());
            if (uris.isEmpty()) return;
            final boolean gif = req == REQ_GIF;
            toast(gif ? "Adding " + uris.size() + (uris.size() == 1 ? " GIF…" : " GIFs…") : "Making " + uris.size() + (uris.size() == 1 ? " sticker…" : " stickers…"));
            new Thread(() -> {
                int ok = 0, cut = 0;
                for (android.net.Uri u : uris) {
                    if (gif) {
                        java.io.File f = new java.io.File(Media.dir(this, "gifs"), "gif_" + System.currentTimeMillis() + "_" + ok + ".gif");
                        try (java.io.InputStream in = getContentResolver().openInputStream(u); java.io.OutputStream out = new java.io.FileOutputStream(f)) {
                            byte[] buf = new byte[16384]; int n; long tot = 0;
                            while ((n = in.read(buf)) > 0) { tot += n; if (tot > 15L * 1024 * 1024) throw new java.io.IOException("too big"); out.write(buf, 0, n); }
                            ok++;
                        } catch (Exception e) { f.delete(); }
                    } else {
                        boolean[] c = new boolean[1];
                        if (StickerMaker.make(this, u, c) != null) { ok++; if (c[0]) cut++; }
                    }
                }
                final int fo = ok, fc = cut;
                runOnUiThread(() -> {
                    renderMedia();
                    if (gif) toast(fo == 0 ? "Couldn't add those GIFs" : "Added " + fo + (fo == 1 ? " GIF" : " GIFs"));
                    else if (fo == 0) toast("Couldn't make stickers from those photos");
                    else if (fc < fo) toast("Made " + fo + " — " + (fo - fc) + " as rounded photos (the cut-out needs Google Play services, or no clear subject was found)");
                    else toast("Made " + fo + (fo == 1 ? " sticker" : " stickers"));
                });
            }).start();
            return;
        }
        if (req == REQ_SWIPES && res == RESULT_OK && data != null && data.getData() != null) {
            try (java.io.InputStream in = new java.io.FileInputStream(new java.io.File(getFilesDir(), "swipes.jsonl"));
                 java.io.OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                toast("Swipe recordings saved");
            } catch (Exception e) { toast("Couldn't save the file"); }
            return;
        }
        if ((req == REQ_BACKUP || req == REQ_RESTORE) && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            if (req == REQ_BACKUP) {
                try (java.io.OutputStream out = getContentResolver().openOutputStream(u, "wt")) {
                    out.write(prefs.exportAll().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    toast("Backup saved");
                } catch (Exception e) { toast("Couldn't save the backup"); }
            } else {
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                    String json = new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                    new android.app.AlertDialog.Builder(this)
                            .setTitle("Restore this backup?")
                            .setMessage("This replaces your current settings and everything Glass Keys has learned on this phone.")
                            .setPositiveButton("Restore", (d, w) -> {
                                try {
                                    int n = prefs.importAll(json);
                                    toast("Restored " + n + " items");
                                    recreate();
                                } catch (Exception e) { toast("That isn't a Glass Keys backup"); }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                } catch (Exception e) { toast("Couldn't read that file"); }
            }
            return;
        }
        if (req != REQ_PHOTO || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, bounds); }
                int sample = 1;
                while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1400) sample *= 2;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                Bitmap src;
                try (InputStream in = getContentResolver().openInputStream(uri)) { src = BitmapFactory.decodeStream(in, null, o); }
                if (src == null) throw new Exception();
                try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "backdrop.jpg"))) {
                    src.compress(Bitmap.CompressFormat.JPEG, 90, out);
                }
                prefs.setInt("bgmode", 2);
                runOnUiThread(() -> { toast("Photo set — open the keyboard to see it"); recreate(); });
            } catch (Exception e) {
                runOnUiThread(() -> toast("Couldn't open that photo"));
            }
        }).start();
    }

    // ------------------------------------------------------------------ widgets

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 13, true);
        t.setAlpha(0.7f);
        t.setPadding(0, (int) (12 * dp), 0, (int) (6 * dp));
        return t;
    }

    private GradientDrawable pill(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp * dp);
        g.setStroke((int) Math.max(1, dp), 0x40FFFFFF);
        return g;
    }

    private void renderOrders(LinearLayout list) {
        list.removeAllViews();
        List<Prefs.Order> os = prefs.orders();
        if (os.isEmpty()) {
            TextView e = text("No orders yet.", 14, false);
            e.setAlpha(0.6f);
            e.setPadding(0, (int) (6 * dp), 0, 0);
            list.addView(e);
            return;
        }
        TextView sum = text(Business.daySummary(os).replace("*", ""), 13, false);
        sum.setAlpha(0.85f);
        sum.setPadding(0, (int) (6 * dp), 0, (int) (8 * dp));
        list.addView(sum);
        for (int i = 0; i < Math.min(40, os.size()); i++) {
            final Prefs.Order o = os.get(i);
            TextView t = text(Business.when(o.time) + (o.note.isEmpty() ? "" : " · " + o.note) + "\n" + o.items + " — " + Business.rupees(o.total)
                    + (o.paid ? " · paid ✓" : " · unpaid") + (o.delivered ? " · delivered ✓" : ""), 14, false);
            t.setBackground(pill(o.paid && o.delivered ? 0x14FFFFFF : 0x24FFFFFF, 14));
            t.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (8 * dp));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = (int) (6 * dp);
            t.setOnClickListener(v -> {
                EditText in = new EditText(this);
                in.setText(o.note);
                in.setHint("Customer name / note");
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Order · " + Business.rupees(o.total))
                        .setView(in)
                        .setPositiveButton("Save", (d, w) -> { setOrder(o.id, in.getText().toString().trim(), null, null); renderOrders(list); })
                        .setNeutralButton(o.paid ? "Mark unpaid" : "Mark paid", (d, w) -> { setOrder(o.id, null, !o.paid, null); renderOrders(list); })
                        .setNegativeButton(o.delivered ? "Not delivered" : "Delivered", (d, w) -> { setOrder(o.id, null, null, !o.delivered); renderOrders(list); })
                        .show();
            });
            t.setOnLongClickListener(v -> {
                new android.app.AlertDialog.Builder(this).setTitle("Delete this order?")
                        .setPositiveButton("Delete", (d, w) -> {
                            List<Prefs.Order> l = prefs.orders();
                            l.removeIf(x -> x.id == o.id);
                            prefs.saveOrders(l);
                            renderOrders(list);
                        }).setNegativeButton("Cancel", null).show();
                return true;
            });
            list.addView(t, lp);
        }
    }

    private void renderUserWords(LinearLayout list) {
        list.removeAllViews();
        java.util.List<String> l = prefs.userWords();
        if (l.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        TextView hint = text("Tap a word to remove it", 12, false);
        hint.setAlpha(0.6f);
        hint.setPadding(0, (int) (6 * dp), 0, (int) (4 * dp));
        list.addView(hint);
        LinearLayout row = null;
        float rowW = 0, maxW = getResources().getDisplayMetrics().widthPixels - 72 * dp;
        for (String w : l) {
            TextView chip = text(w, 14, false);
            chip.setBackground(pill(0x1FFFFFFF, 14));
            chip.setPadding((int) (12 * dp), (int) (7 * dp), (int) (12 * dp), (int) (7 * dp));
            chip.setOnClickListener(v -> {
                java.util.List<String> cur = prefs.userWords();
                cur.remove(w);
                prefs.saveUserWords(cur);
                renderUserWords(list);
            });
            chip.measure(0, 0);
            float cw = chip.getMeasuredWidth() + 8 * dp;
            if (row == null || rowW + cw > maxW) {
                row = new LinearLayout(this);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
                rl.bottomMargin = (int) (8 * dp);
                list.addView(row, rl);
                rowW = 0;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = (int) (8 * dp);
            row.addView(chip, lp);
            rowW += cw;
        }
    }

    private void setOrder(long id, String note, Boolean paid, Boolean delivered) {
        List<Prefs.Order> l = prefs.orders();
        for (Prefs.Order o : l) if (o.id == id) {
            if (note != null) o.note = note;
            if (paid != null) o.paid = paid;
            if (delivered != null) o.delivered = delivered;
        }
        prefs.saveOrders(l);
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x1FFFFFFF, 0x0DFFFFFF});
        g.setCornerRadius(22 * dp);
        g.setStroke((int) Math.max(1, dp), 0x55FFFFFF);
        c.setBackground(g);
        int p = (int) (16 * dp);
        c.setPadding(p, p, p, p);
        TextView t = text(title, 18, true);
        t.setPadding(0, 0, 0, (int) (6 * dp));
        c.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (14 * dp);
        col.addView(c, lp);
        return c;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setBackground(pill(0x2EFFFFFF, 14));
        b.setOnClickListener(l);
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, (int) (48 * dp));
        lp.topMargin = (int) (6 * dp);
        lp.bottomMargin = (int) (6 * dp);
        lp.leftMargin = (int) (2 * dp);
        lp.rightMargin = (int) (2 * dp);
        b.setLayoutParams(lp);
        return b;
    }

    private Button smallButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(pill(0x26FFFFFF, 10));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding((int) (12 * dp), 0, (int) (12 * dp), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, (int) (38 * dp));
        lp.leftMargin = (int) (6 * dp);
        b.setLayoutParams(lp);
        return b;
    }

    private Switch toggle(String s, String key, boolean def) {
        Switch sw = new Switch(this);
        sw.setText(s);
        sw.setTextColor(Color.WHITE);
        sw.setTextSize(15);
        sw.setChecked(prefs.bool(key, def));
        sw.setPadding(0, (int) (8 * dp), 0, (int) (8 * dp));
        sw.setOnCheckedChangeListener((b, v) -> prefs.setBool(key, v));
        return sw;
    }

    private EditText field(String hint, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0x88FFFFFF);
        e.setTextColor(Color.WHITE);
        e.setInputType(InputType.TYPE_CLASS_TEXT | (multi ? InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES : 0));
        e.setBackground(pill(0x1AFFFFFF, 12));
        e.setPadding((int) (12 * dp), (int) (10 * dp), (int) (12 * dp), (int) (10 * dp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (8 * dp);
        e.setLayoutParams(lp);
        return e;
    }

    interface OnChoice { void chose(String v); }

    private View choice(String[] labels, String[] values, String current, OnChoice cb) {
        LinearLayout r = new LinearLayout(this);
        TextView[] views = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = text(labels[i], 14, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding((int) (8 * dp), (int) (12 * dp), (int) (8 * dp), (int) (12 * dp));
            views[i] = t;
            // many options: natural widths in a sideways-scrolling row instead of squeezing them
            LinearLayout.LayoutParams lp = labels.length > 5 ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(0, -2, 1);
            if (labels.length > 5) t.setPadding((int) (14 * dp), (int) (12 * dp), (int) (14 * dp), (int) (12 * dp));
            lp.rightMargin = (int) (6 * dp);
            r.addView(t, lp);
        }
        Runnable paint = null;
        final String[] sel = {current};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            views[i].setOnClickListener(v -> {
                sel[0] = values[idx];
                cb.chose(values[idx]);
                for (int k = 0; k < views.length; k++)
                    views[k].setBackground(pill(values[k].equals(sel[0]) ? 0x807C5CFF : 0x1AFFFFFF, 12));
            });
            views[i].setBackground(pill(values[i].equals(current) ? 0x807C5CFF : 0x1AFFFFFF, 12));
        }
        if (labels.length > 5) {
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(r);
            return hs;
        }
        return r;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void renderMedia() {
        if (mediaRow == null) return;
        mediaRow.removeAllViews();
        java.util.List<java.io.File> all = Media.all(this);
        int stickers = 0;
        for (java.io.File f : all) if (!Media.isGif(f)) stickers++;
        mediaInfo.setText(all.isEmpty() ? "Nothing yet." : stickers + (stickers == 1 ? " sticker · " : " stickers · ") + (all.size() - stickers) + " GIFs");
        for (java.io.File f : all) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(Media.thumb(f, (int) (72 * dp)));
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            iv.setBackground(pill(0x1AFFFFFF, 12));
            int p = (int) (6 * dp);
            iv.setPadding(p, p, p, p);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (72 * dp), (int) (72 * dp));
            lp.rightMargin = (int) (8 * dp);
            lp.topMargin = (int) (8 * dp);
            iv.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                    .setMessage(Media.isGif(f) ? "Remove this GIF?" : "Remove this sticker?")
                    .setPositiveButton("Remove", (d, w) -> { f.delete(); renderMedia(); })
                    .setNegativeButton("Keep", null).show());
            mediaRow.addView(iv, lp);
        }
    }
}
