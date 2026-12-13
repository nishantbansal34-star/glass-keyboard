package com.nishant.glasskeys;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class GlassIME extends InputMethodService implements KeyboardView.Listener {

    private static final int P_NONE = 0, P_EMOJI = 1, P_CLIP = 2, P_SNIP = 3, P_CALC = 4, P_EDIT = 5, P_STATS = 6, P_BIZ = 7, P_DETECT = 8, P_PRICE = 9, P_ORDERS = 10, P_MEDIA = 11;

    private Prefs prefs;
    private Dictionary dict;
    private GlassPainter gp;
    private Theme theme;
    private float dp;

    private RootView root;
    private StripView strip;
    private FrameLayout content;
    private KeyboardView keyboard;
    private View overlay;
    private int panel = P_NONE;

    // panels
    private LinearLayout emojiPanel;
    private EmojiGrid emojiGrid;
    private ScrollView emojiScroll;
    private PadView emojiTabs;
    private int emojiTab = 1;
    private ScrollView clipScroll, snipScroll, mediaScroll;
    private MediaGrid mediaGrid;
    private CardList clipList, snipList;
    private LinearLayout calcPanel;
    private View calcDisplay;
    private PadView calcPad;
    private String calcExpr = "";
    private PadView editPad;
    private PadView bizPad;
    private List<Business.Found> lastClipFound = new ArrayList<>();
    private double requestedAmount = -1;
    private boolean selectMode;

    // languages: 0 English, 1 Hinglish → हिंदी, 2 हिंदी keys
    private int lang;
    private java.util.Map<String, Integer> hiPicks = new java.util.HashMap<>();
    // emoji search (typed on the keyboard, results in the bar)
    private boolean emojiSearch;
    private final StringBuilder emojiQuery = new StringBuilder();
    // price list order being built
    private final java.util.LinkedHashMap<Integer, Integer> cart = new java.util.LinkedHashMap<>();
    private double orderSent = -1;

    // typing state
    private final StringBuilder composing = new StringBuilder();
    private String prevWord = null;
    private String prevWord2 = null;
    private boolean noSuggest, noLearn, noAutoCorrect, noAutoCaps, isPassword;
    private String lastCorrOriginal, lastCorrReplacement;
    private long lastSpaceTime;
    private boolean toolbarForced;

    // clipboard
    private ClipboardManager cm;
    private long lastClipTime;
    private String lastClipText;
    /** Phone got unlocked while we ran in locked mode: restart (the system brings the keyboard back) to load your data. */
    private boolean unlockedRestart;
    /** Fancy letters (𝗕𝗼𝗹𝗱, 𝓢𝓬𝓻𝓲𝓹𝓽…): -1 = off. The picker row shows while choosing. */
    private int fancyStyle = -1;
    private boolean fancyPicker;

    /** Picks a letter style. Selected text is restyled straight away; new letters come out in the style. */
    private void setFancy(int style) {
        fancyPicker = false;
        InputConnection ic = getCurrentInputConnection();
        CharSequence sel = ic == null ? null : ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) {
            String plain = FancyText.plain(sel.toString());
            ic.commitText(style < 0 ? plain : FancyText.apply(plain, style), 1);
            fancyStyle = -1;          // a one-off restyle: keep typing normally
        } else {
            fancyStyle = style;
        }
        if (keyboard != null) keyboard.glideEnabled = fancyStyle < 0 && prefs.bool("glide", true) && lang == 0;
        updateStrip();
    }
    TypingStats stats;
    private long lastMirror, lastSysDict;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean reducedMotion;
    private android.widget.HorizontalScrollView autofillBar;
    private LinearLayout autofillRow;
    private int autofillGen;
    /** File name (files/clipimg) of an image copied in the last minute, for the paste chip. */
    private String lastClipImg;
    private final java.util.Map<String, Bitmap> clipThumbs = new java.util.HashMap<>();
    private final ClipboardManager.OnPrimaryClipChangedListener clipListener = this::onClipChanged;

    // voice
    private SpeechRecognizer recognizer;
    private boolean listening;
    private String partialVoice = "";

    private Vibrator vibrator;
    private AudioManager audio;

    @Override
    public void onCreate() {
        super.onCreate();
        Theme.initDynamic(this);
        // Right after a restart (before the first unlock) your data is still encrypted: run with the
        // settings copy and learn nothing; restart cleanly once the phone is unlocked.
        boolean locked = Build.VERSION.SDK_INT >= 24 && !((android.os.UserManager) getSystemService(USER_SERVICE)).isUserUnlocked();
        prefs = new Prefs(locked ? createDeviceProtectedStorageContext() : this);
        prefs.locked = locked;
        stats = new TypingStats(prefs);
        if (locked) {
            registerReceiver(new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    unlockedRestart = true;
                    if (keyboard == null || !keyboard.isShown()) android.os.Process.killProcess(android.os.Process.myPid());
                }
            }, new android.content.IntentFilter(Intent.ACTION_USER_UNLOCKED));
        } else {
            prefs.mirrorToDeviceStorage(this);
            loadSystemDictionary();
        }
        if (!prefs.bool("wallMigrated3", false)) {
            // back to the look you liked: glass lit by your wallpaper's colours
            if (prefs.bgMode() == 5) prefs.setInt("bgmode", 4);
            prefs.setBool("wallMigrated3", true);
            prefs.setBool("wallMigrated2", true);
            prefs.setBool("wallMigrated", true);
        }
        if (!prefs.bool("wallMigrated2", false)) {
            // "Wallpaper" now means your real wallpaper image when allowed (colours otherwise)
            if (prefs.bgMode() == 4 || prefs.bgMode() == 3) prefs.setInt("bgmode", 5);
            prefs.setBool("wallMigrated2", true);
            prefs.setBool("wallMigrated", true);
        }
        if (!prefs.bool("wallMigrated", false)) {
            // new default: glass lit by your wallpaper's colours
            if (prefs.bgMode() == 3) prefs.setInt("bgmode", 4);
            prefs.setBool("wallMigrated", true);
        }
        if (!prefs.bool("amoledMigrated", false)) {
            // one-time switch to the new dark AMOLED look
            prefs.setInt("bgmode", 3);
            prefs.setBool("darkglass", true);
            prefs.setBool("amoledMigrated", true);
        }
        dict = new Dictionary(this, prefs);
        new Thread(() -> { try { phrases.load(getAssets().open("phrases.txt")); } catch (Exception ignored) { } }).start();
        dp = getResources().getDisplayMetrics().density;
        gp = new GlassPainter(dp);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.addPrimaryClipChangedListener(clipListener);
    }

    @Override
    public void onDestroy() {
        if (cm != null) cm.removePrimaryClipChangedListener(clipListener);
        stopVoice();
        dict.flush();
        super.onDestroy();
    }

    @Override
    public boolean onEvaluateFullscreenMode() { return false; }

    // ================================================================= views

    /** Root container that paints the frosted glass backdrop behind everything. */
    private LiquidBackdrop liquid;
    private long lastNavTint;

    /** Root container that paints the living frosted-glass backdrop behind everything. */
    private class RootView extends FrameLayout {
        RootView(Context c) { super(c); setWillNotDraw(false); setClipChildren(false); }
        void refresh() {
            boolean shadow = prefs.pack() == 1;
            if (liquid != null) {
                liquid.setPhoto(loadCustomBackdrop(), shadow || prefs.bgMode() == 5 ? 0 : prefs.photoBlur());
                int mode = prefs.bgMode();
                boolean realWall = !shadow && mode == 5 && cachedPhoto != null && "wall".equals(cachedPhotoKey);
                liquid.black = !shadow && (mode == 3 || mode == 4 || (mode == 5 && !realWall));
                liquid.setWallpaperColors(!shadow && (mode == 4 || (mode == 5 && !realWall)) ? wallpaperColors() : null);
                android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
                ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
                liquid.setScreenAlign(realWall, dm.widthPixels, dm.heightPixels);
                liquid.photoDim = shadow ? 8 : prefs.darkGlass() ? prefs.photoDim() : Math.min(prefs.photoDim(), 15);
            }
            gp.setPack(prefs.pack());
            gp.setAmoled(prefs.darkGlass());
            gp.setImmersive(prefs.immersive());
            // bright photo behind the glass -> frosted light glass with dark text, automatically
            if (!shadow && prefs.bgMode() == 2 && liquid != null && liquid.photoLuma > 0.6f) {
                theme = theme.lightVariant();
                keyboard.configure(theme, prefs.numberRow(), prefs.oneHanded(), prefs.keyPopup(), prefs.glassRipple());
                strip.setTheme(theme);
            }
            gp.clearSprites();
            invalidate();
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            if (keyboard != null) { keyboard.rootW = w; keyboard.rootH = h; }
        }
        /** Size ourselves to the keyboard column only — never stretch to the full-height IME window. */
        @Override protected void onMeasure(int wSpec, int hSpec) {
            View col = getChildAt(0);
            int w = MeasureSpec.getSize(wSpec);
            col.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int h = col.getMeasuredHeight() + getPaddingBottom();
            int ew = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), eh = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
            for (int i = 1; i < getChildCount(); i++) getChildAt(i).measure(ew, eh);
            setMeasuredDimension(w, h);
        }
        @Override protected void onDraw(Canvas c) {
            boolean motion = prefs.glassRipple() && !reducedMotion;
            if (gp.immersiveActive() || gp.pack == 2) c.drawColor(0xFF000000);   // immersive glass / Still sit on pure black
            else liquid.draw(c, getWidth(), getHeight(), theme, liveBlurActive, motion);
            if (gp.pack == 3) c.drawColor(0x6B000000);   // matches the reference: dark backdrop, colour still glowing through   // Soft Glass: a slightly deeper, calmer backdrop
            gp.setSource(liquid.source(), liquid.sourceScaleX(getWidth()), liquid.sourceScaleY(getHeight()));
            android.graphics.Bitmap soft = liquid.softSource();
            gp.setSoftSource(soft, soft.getWidth() / (float) Math.max(1, getWidth()), soft.getHeight() / (float) Math.max(1, getHeight()));
            long now = SystemClock.uptimeMillis();
            if (now - lastNavTint > 900) { lastNavTint = now; tintNavBar(); }
            if (motion && (liquid.awake() || liquid.lightPower > 0.01f)) {
                postInvalidateOnAnimation();
                // keys refract the moving backdrop, so they redraw with it
                if (keyboard != null && keyboard.getVisibility() == View.VISIBLE) keyboard.invalidate();
                if (strip != null) strip.invalidate();
            }
        }
    }

    private void tintNavBar() {
        Window w = getWindow() != null ? getWindow().getWindow() : null;
        if (w != null && liquid != null) w.setNavigationBarColor(gp.immersiveActive() || gp.pack == 2 ? 0xFF000000 : liquid.bottomColor(theme));
    }

    @Override
    public void onTouchPoint(float x, float y) {
        if (root == null || liquid == null) return;
        float nx = (x + keyboard.getLeft()) / Math.max(1, root.getWidth());
        float ny = (y + strip.getHeight()) / Math.max(1, root.getHeight());
        // (the moving light pool is gone: it redrew the whole keyboard every frame while typing)
    }

    private boolean liveBlurActive;

    /** True when Android lets us read the wallpaper image (needs "All files access" on Android 11+). */
    static boolean canReadWallpaper(Context c) {
        if (Build.VERSION.SDK_INT >= 30) return android.os.Environment.isExternalStorageManager();
        return c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    /** Your actual home-screen wallpaper image, or null (then the colour atmosphere is used). */
    private Bitmap realWallpaper() {
        if (!canReadWallpaper(this)) { cachedPhotoKey = null; return null; }
        try {
            android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(this);
            int id = wm.getWallpaperId(android.app.WallpaperManager.FLAG_SYSTEM);
            if ("wall".equals(cachedPhotoKey) && cachedPhoto != null && id == cachedWallId) return cachedPhoto;
            android.graphics.drawable.Drawable d = wm.getDrawable();
            if (d == null) return null;
            Bitmap b;
            if (d instanceof android.graphics.drawable.BitmapDrawable) b = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
            else {
                int iw = Math.max(1, Math.min(1440, d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : 1080));
                int ih = Math.max(1, Math.min(3200, d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : 2400));
                b = Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(b);
                d.setBounds(0, 0, iw, ih);
                d.draw(cv);
            }
            // keep memory modest: the keyboard only ever shows a soft strip of it
            if (b.getWidth() > 1080) b = Bitmap.createScaledBitmap(b, 1080, Math.max(1, b.getHeight() * 1080 / b.getWidth()), true);
            cachedPhoto = b;
            cachedPhotoKey = "wall";
            cachedWallId = id;
            return b;
        } catch (Exception e) {
            cachedPhotoKey = null;
            return null;
        }
    }

    private int cachedWallId = -1;

    /** The wallpaper's main colours (Android shares these without any permission). */
    private int[] wallpaperColors() {
        if (Build.VERSION.SDK_INT < 27) return null;
        try {
            android.app.WallpaperColors wc = android.app.WallpaperManager.getInstance(this)
                    .getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM);
            if (wc == null) return null;
            int p = wc.getPrimaryColor().toArgb();
            int s2 = wc.getSecondaryColor() != null ? wc.getSecondaryColor().toArgb() : p;
            int t3 = wc.getTertiaryColor() != null ? wc.getTertiaryColor().toArgb() : s2;
            return new int[]{p, s2, t3};
        } catch (Exception e) {
            return null;
        }
    }

    private Bitmap cachedPhoto;
    private String cachedPhotoKey;

    /** The picture shown behind the glass: none (flowing colours), built-in bloom, or the user's photo. */
    private Bitmap loadCustomBackdrop() {
        if (prefs.pack() == 1) {
            if ("shadow".equals(cachedPhotoKey) && cachedPhoto != null) return cachedPhoto;
            try (java.io.InputStream in = getAssets().open("shadow.jpg")) { cachedPhoto = BitmapFactory.decodeStream(in); }
            catch (Exception e) { cachedPhoto = null; }
            cachedPhotoKey = "shadow";
            return cachedPhoto;
        }
        int mode = prefs.bgMode();
        if (mode == 5) return BuildConfig.PLAY ? null : realWallpaper();
        if (mode == 0 || mode == 3 || mode == 4) return null;
        File f = new File(getFilesDir(), "backdrop.jpg");
        String key = mode == 2 && f.exists() ? f.getAbsolutePath() + f.lastModified() : "bloom";
        if (key.equals(cachedPhotoKey) && cachedPhoto != null) return cachedPhoto;
        Bitmap b = null;
        try {
            if (mode == 2 && f.exists()) b = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (b == null) {
                try (java.io.InputStream in = getAssets().open("bloom.jpg")) { b = BitmapFactory.decodeStream(in); }
            }
        } catch (Exception e) { b = null; }
        cachedPhoto = b;
        cachedPhotoKey = key;
        return b;
    }

    @Override
    public View onCreateInputView() {
        theme = Theme.get(prefs.theme());
        liquid = new LiquidBackdrop(dp);
        root = new RootView(this);
        gp.setRoot(root);
        // Apps targeting Android 15+ draw the keyboard behind the navigation bar: keep the keys above it
        if (Build.VERSION.SDK_INT >= 35 && getApplicationInfo().targetSdkVersion >= 35) {
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                int nb = ins.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                if (v.getPaddingBottom() != nb) { v.setPadding(0, 0, 0, nb); v.requestLayout(); }
                return ins;
            });
        }

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);

        strip = new StripView(this, gp);
        strip.feedback = () -> feedback(false);
        FrameLayout stripFrame = new FrameLayout(this);
        stripFrame.setClipChildren(false);
        stripFrame.addView(strip, new FrameLayout.LayoutParams(-1, -1));
        // passwords / OTPs from the autofill service (Android 11+) appear here, over the strip
        autofillBar = new android.widget.HorizontalScrollView(this);
        autofillBar.setHorizontalScrollBarEnabled(false);
        autofillRow = new LinearLayout(this);
        autofillRow.setOrientation(LinearLayout.HORIZONTAL);
        autofillRow.setGravity(Gravity.CENTER_VERTICAL);
        autofillRow.setPadding((int) (8 * dp), 0, (int) (8 * dp), 0);
        autofillBar.addView(autofillRow, new FrameLayout.LayoutParams(-2, -1));
        autofillBar.setVisibility(View.GONE);
        stripFrame.addView(autofillBar, new FrameLayout.LayoutParams(-1, -1));
        column.addView(stripFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (54 * dp)));

        content = new FrameLayout(this);
        content.setClipChildren(false);
        keyboard = new KeyboardView(this, gp);
        keyboard.setListener(this);
        keyboard.backdrop = liquid;
        keyboard.decoder = new GlideDecoder(dict);
        keyboard.decoder.setOffsets(prefs.str("swipeoffsets", ""));
        TapModel.setOffsets(prefs.str("tapoffsets", ""));
        content.addView(keyboard, new FrameLayout.LayoutParams(-1, -1));
        column.addView(content, new LinearLayout.LayoutParams(-1, keyboardHeight()));

        root.addView(column, new FrameLayout.LayoutParams(-1, -2));

        overlay = new View(this) {
            @Override protected void onDraw(Canvas c) { keyboard.drawOverlay(c, strip.getHeight()); }
        };
        overlay.setWillNotDraw(false);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        keyboard.overlay = overlay;
        keyboard.overflowAbove = 54 * dp;

        buildPanels();
        applySettings();
        return root;
    }

    private int keyboardHeight() {
        int rows = prefs.numberRow() || prefs.lang() == 2 ? 5 : 4;
        return (int) ((rows * prefs.keyHeightDp() + 8) * dp);
    }

    private boolean contactsLoaded;

    /** Contact first/last names → suggestions with the right capitals (only if you turned it on). */
    private void loadContactNames() {
        boolean on = prefs.bool("contactnames", false)
                && checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!on) { if (contactsLoaded) { dict.setContactNames(null); contactsLoaded = false; } return; }
        if (contactsLoaded) return;
        contactsLoaded = true;
        new Thread(() -> {
            java.util.Map<String, String> m = new java.util.HashMap<>();
            try (android.database.Cursor c = getContentResolver().query(android.provider.ContactsContract.Contacts.CONTENT_URI,
                    new String[]{android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY}, null, null, null)) {
                if (c != null) while (c.moveToNext()) {
                    String n = c.getString(0);
                    if (n == null) continue;
                    for (String part : n.split("[\\s,.()\\-]+")) {
                        if (part.length() < 2 || part.length() > 20) continue;
                        boolean letters = true;
                        for (int i = 0; i < part.length(); i++) if (!Character.isLetter(part.charAt(i))) { letters = false; break; }
                        if (letters) m.put(part.toLowerCase(), part);
                    }
                }
            } catch (Exception ignored) { }
            dict.setContactNames(m);
        }).start();
    }

    private void applySettings() {
        loadContactNames();
        if (keyboard != null) keyboard.trackpadEnabled = prefs.bool("trackpad", true);
        if (keyboard != null) keyboard.longPressMs = prefs.integer("longpress", 330);
        if (keyboard != null && keyboard.labelFont != prefs.integer("keyfont", 0)) { keyboard.labelFont = prefs.integer("keyfont", 0); keyboard.invalidate(); }
        if (prefs.bool("swipereset", false) && keyboard != null && keyboard.decoder != null) {
            keyboard.decoder.resetOffsets();
            TapModel.reset();
            prefs.setStr("tapoffsets", "");
            prefs.setBool("swipereset", false);
            offsetsDirty = false;
        }
        theme = prefs.pack() == 1 ? Theme.SHADOW : prefs.pack() == 2 ? Theme.STILL : prefs.pack() == 3 ? Theme.SOFT : Theme.get(prefs.theme());
        keyboard.configure(theme, prefs.numberRow(), prefs.oneHanded(), prefs.keyPopup(), prefs.glassRipple());
        keyboard.capsLabels = prefs.capsLabels();
        lang = prefs.lang();
        dict.setMixHinglish(prefs.bool("mixhinglish", true));
        hiPicks = prefs.hiPicks();
        boolean showLang = prefs.bool("hindi", true), stop = lang == 2, comma = prefs.bool("commakey", true);
        if (showLang != Layouts.showLang || stop != Layouts.hindiStop || comma != Layouts.showComma) {
            Layouts.showLang = showLang;
            Layouts.showComma = comma;
            Layouts.hindiStop = stop;
            keyboard.reload();
        }
        keyboard.glideEnabled = prefs.bool("glide", true) && lang == 0;
        keyboard.trailEnabled = prefs.bool("trail", true);
        strip.setTheme(theme);
        for (View v : new View[]{emojiGrid, emojiTabs, clipList, snipList, calcPad, editPad, bizPad})
            if (v instanceof PadView) ((PadView) v).setTheme(theme);
        emojiGrid.setTheme(theme);
        if (calcDisplay instanceof CalcDisplay) ((CalcDisplay) calcDisplay).setTheme(theme);
        clipList.setTheme(theme);
        if (mediaGrid != null) mediaGrid.setTheme(theme);
        snipList.setTheme(theme);
        ViewGroup.LayoutParams lp = content.getLayoutParams();
        int hgt = keyboardHeight();
        if (lp.height != hgt) { lp.height = hgt; content.setLayoutParams(lp); }
        root.refresh();
        styleWindow();
    }

    private void styleWindow() {
        Window w = getWindow() != null ? getWindow().getWindow() : null;
        if (w == null) return;
        w.setNavigationBarColor(gp.pack == 2 || gp.immersiveActive() ? 0xFF000000 : liquid != null ? liquid.bottomColor(theme) : theme.base);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            int flags = w.getDecorView().getSystemUiVisibility();
            if (theme.dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            else flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        }
        boolean want = prefs.liveBlur() && Build.VERSION.SDK_INT >= 31;
        boolean active = false;
        if (want) {
            android.view.WindowManager wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            View decor = w.getDecorView();
            // Only blur when our window is no taller than the keyboard, so the app above never gets blurred.
            boolean fits = decor.getHeight() > 0 && root.getHeight() > 0 && decor.getHeight() <= root.getHeight() + 64 * dp;
            if (wm.isCrossWindowBlurEnabled() && fits) {
                w.setBackgroundDrawable(new ColorDrawable(0));
                w.setBackgroundBlurRadius((int) (28 * dp));
                active = true;
            } else if (!fits && decor.getHeight() > 0) {
                prefs.setBool("liveblurUnsupported", true);
            }
        } else if (Build.VERSION.SDK_INT >= 31) {
            w.setBackgroundBlurRadius(0);
        }
        if (active != liveBlurActive) { liveBlurActive = active; root.refresh(); }
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        if (root != null) root.post(this::styleWindow);
    }

    // ================================================================= input lifecycle

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        Theme.initDynamic(this);   // Material You follows wallpaper / dark-mode changes

        if (!prefs.locked && SystemClock.uptimeMillis() - lastSysDict > 600_000) { lastSysDict = SystemClock.uptimeMillis(); loadSystemDictionary(); }
        dict.reloadLearned();
        applySettings();
        composing.setLength(0);
        prevWord = null; prevWord2 = null;
        lastCorrOriginal = null;
        toolbarForced = false;
        toolbarMore = false;
        glideWord = false;
        glidePreview = null;
        selectMode = false;
        emojiSearch = false;
        if (!restarting) showPanel(P_NONE);

        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        int var = info.inputType & InputType.TYPE_MASK_VARIATION;
        isPassword = cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
                || cls == InputType.TYPE_CLASS_NUMBER && var == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        boolean urlOrEmail = cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_URI
                || var == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || var == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS);
        noSuggest = isPassword || !prefs.suggestions() || cls != InputType.TYPE_CLASS_TEXT;
        noAutoCorrect = noSuggest || urlOrEmail || !prefs.autoCorrect() || var == InputType.TYPE_TEXT_VARIATION_FILTER
                || (info.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0;
        noAutoCaps = urlOrEmail || isPassword || !prefs.autoCaps();
        noLearn = isPassword || !prefs.learnWords() || prefs.incognito()
                || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;

        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME)
            keyboard.setPage(Layouts.SYM1);
        else keyboard.setPage(alphaPage());

        keyboard.setSpaceLabel(spaceLabel());
        configureEnter(info);
        keyboard.setShift(KeyboardView.SHIFT_OFF);
        updateShift();
        updateStrip();
        reducedMotion = Motion.reduced(this);
        keyboard.reducedMotion = reducedMotion;
        if (strip != null) strip.reducedMotion = reducedMotion;
    }

    @Override
    public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        if (fancyStyle >= 0 || fancyPicker) { fancyStyle = -1; fancyPicker = false; if (keyboard != null) keyboard.glideEnabled = prefs.bool("glide", true) && lang == 0; }
        if (unlockedRestart) { android.os.Process.killProcess(android.os.Process.myPid()); return; }
        stats.flush();
        if (!prefs.locked && SystemClock.uptimeMillis() - lastMirror > 60_000) { lastMirror = SystemClock.uptimeMillis(); prefs.mirrorToDeviceStorage(this); }
        hideAutofill();
        stopVoice();
        dict.flush();
        if (offsetsDirty && keyboard != null && keyboard.decoder != null) { prefs.setStr("swipeoffsets", keyboard.decoder.offsets()); offsetsDirty = false; }
        if (tapsDirty) { prefs.setStr("tapoffsets", TapModel.offsets()); tapsDirty = false; }
        composing.setLength(0);
    }

    private void configureEnter(EditorInfo info) {
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiLine = (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if ((info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0 || multiLine && action != EditorInfo.IME_ACTION_SEND) {
            keyboard.setEnter(GlassPainter.IC_ENTER, null);
            return;
        }
        switch (action) {
            case EditorInfo.IME_ACTION_SEARCH: keyboard.setEnter(GlassPainter.IC_SEARCH, null); break;
            case EditorInfo.IME_ACTION_SEND: keyboard.setEnter(GlassPainter.IC_SEND, null); break;
            case EditorInfo.IME_ACTION_GO: keyboard.setEnter(0, "Go"); break;
            case EditorInfo.IME_ACTION_NEXT: keyboard.setEnter(GlassPainter.IC_ARROW_RIGHT, null); break;
            case EditorInfo.IME_ACTION_DONE: keyboard.setEnter(GlassPainter.IC_CHECK, null); break;
            default: keyboard.setEnter(GlassPainter.IC_ENTER, null);
        }
    }

    private long lastEditTime;
    private boolean autoSpaced;

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        // A cursor change we didn't just cause = the user tapped elsewhere in the text.
        boolean ours = SystemClock.uptimeMillis() - lastEditTime < 350;
        boolean movedInsideWord = candidatesEnd != -1 && (newSelStart != newSelEnd || newSelStart != candidatesEnd);
        if (!ours || movedInsideWord) {
            if (composing.length() > 0) {
                composing.setLength(0);
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.finishComposingText();
            }
            if (!ours) { prevWord = null; prevWord2 = null; lastCorrOriginal = null; autoSpaced = false; }
        }
        if (keyboard == null) return;
        updateShift();
        updateStrip();
    }

    // ================================================================= typing

    private boolean isWordChar(String s) {
        if (s.length() == 0) return false;
        int cp = s.codePointAt(0);
        return Character.isLetter(cp) || (s.equals("'") && composing.length() > 0) || (Character.isDigit(cp) && composing.length() > 0);
    }

    private int alphaPage() { return lang == 2 ? Layouts.HINDI : Layouts.ALPHA; }

    private static final String[] LANG_NAMES = {"English", "Hinglish → हिंदी", "हिंदी"};

    private String spaceLabel() {
        if (isPassword) return "private";
        if (noLearn) return "incognito";
        return Layouts.showLang ? LANG_NAMES[lang] : "space";
    }

    /** Globe key: English → Hinglish → हिंदी keys → English */
    private void cycleLang() {
        commitComposing();
        int next = (lang + 1) % 3;
        prefs.setInt("lang", next);
        applySettings();
        keyboard.setPage(alphaPage());
        keyboard.setShift(KeyboardView.SHIFT_OFF);
        keyboard.setSpaceLabel(spaceLabel());
        updateShift();
        updateStrip();
    }

    private void toggleIncognito() {
        boolean on = !prefs.incognito();
        prefs.setBool("incognito", on);
        EditorInfo info = getCurrentInputEditorInfo();
        noLearn = isPassword || !prefs.learnWords() || on
                || (info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0);
        keyboard.setSpaceLabel(spaceLabel());
        feedback(true);
        toast(on ? "Incognito on — nothing is learned or saved to clipboard history" : "Incognito off");
        updateStrip();
    }

    /** The orb at the start of the bar. Hold it to switch incognito on/off. */
    private StripView.Cell orb(Runnable tap) {
        StripView.Cell c = StripView.Cell.icon(GlassPainter.IC_SPARKLE, tap);
        c.longAction = this::toggleIncognito;
        c.active = prefs.incognito();
        return c;
    }

    // ---------------- emoji search

    private void startEmojiSearch() {
        showPanel(P_NONE);
        emojiSearch = true;
        emojiQuery.setLength(0);
        if (keyboard.page() != Layouts.ALPHA) keyboard.setPage(Layouts.ALPHA);
        keyboard.setShift(KeyboardView.SHIFT_OFF);
        updateStrip();
    }

    private void endEmojiSearch(boolean backToEmoji) {
        emojiSearch = false;
        emojiQuery.setLength(0);
        if (keyboard.page() != alphaPage()) keyboard.setPage(alphaPage());
        if (backToEmoji) showPanel(P_EMOJI); else updateStrip();
    }

    private void insertEmoji(String e) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.commitText(e, 1);
        prefs.pushRecentEmoji(e);
        if (!noLearn) stats.emoji(e);
        feedback(false);
    }

    /** Emoji offered for a typed word: finish the word, then add the emoji ("happy 😊 "). */
    private void wordThenEmoji(String e) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.beginBatchEdit();
        if (composing.length() > 0) finishWord(ic, false, null);
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        boolean gap = before == null || before.length() == 0 || Character.isWhitespace(before.charAt(0));
        ic.commitText((gap ? "" : " ") + e + " ", 1);
        ic.endBatchEdit();
        prefs.pushRecentEmoji(e);
        if (!noLearn) stats.emoji(e);
        lastEditTime = lastSpaceTime = SystemClock.uptimeMillis();
        autoSpaced = true;
        updateShift();
        updateStrip();
    }

    // ================================================================= swipe typing

    private boolean glideWord;                 // composing text came from a swipe
    private java.util.Map<String, Double> glideCosts;   // decoder cost of each candidate for the current swipe
    private float[][] glidePath, glideRaw;              // the current swipe (resampled / raw), for learning & recording
    private String glideTop, glideCtx1, glideCtx2;      // what the decoder chose first, and the context it had
    private boolean glidePicked;                        // you chose an alternative yourself: never second-guess it
    private List<String> glideAlts = new ArrayList<>();
    private List<String> glidePreview = null;

    private String caseForGlide(String w) {
        w = dict.form(w);
        int st = keyboard.shiftState();
        if (st == KeyboardView.SHIFT_LOCK) return w.toUpperCase();
        if (w.equals("i") || w.startsWith("i'")) return "I" + w.substring(1);
        if (st == KeyboardView.SHIFT_ON) return Character.toUpperCase(w.charAt(0)) + w.substring(1);
        return w;
    }

    @Override
    public void onResizeDrag(float dy) {
        resizeAcc += dy;
        int rows = prefs.numberRow() || prefs.lang() == 2 ? 5 : 4;
        int step = (int) (-resizeAcc / dp / rows);   // dp per row
        if (step == 0) return;
        int h = Math.max(40, Math.min(70, prefs.keyHeightDp() + step));
        resizeAcc += step * rows * dp;
        if (h == prefs.keyHeightDp()) return;
        prefs.setInt("keyheight", h);
        ViewGroup.LayoutParams lp = content.getLayoutParams();
        lp.height = keyboardHeight();
        content.setLayoutParams(lp);
        feedback(false);
    }

    private float resizeAcc;

    @Override
    public String typingPrefix() {
        if (noSuggest || isPassword || lang != 0 || composing.length() > 24) return null;
        for (int i = 0; i < composing.length(); i++) if (!Character.isLetter(composing.charAt(i))) return null;
        return composing.toString().toLowerCase();
    }

    @Override
    public float prefixZipf(String prefix) {
        String key = prevWord2 + "|" + prevWord;
        if (!key.equals(ctxKey)) { ctxKey = key; ctxNext = dict.contextNext(prevWord2, prevWord); }
        return dict.prefixZipf(prefix, ctxNext);
    }

    private String ctxKey;
    private java.util.Map<String, Float> ctxNext;

    @Override
    public void onGlidePreview(List<String> words) {
        glidePreview = words;
        updateStrip();
    }

    @Override
    public void onGlide(List<String> words) {
        glidePreview = null;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (emojiSearch) { updateStrip(); return; }
        if (words.isEmpty()) { updateStrip(); return; }
        lastEditTime = SystemClock.uptimeMillis();
        toolbarForced = false;
        GlideDecoder.Result chosen = keyboard.lastResult;
        // Like iPhone: now that we know the NEXT word, re-check the previous swiped word and fix it if the
        // pair clearly reads better ("of" -> "if" once you swipe "you").
        if (glideWord && !glidePicked && composing.length() > 0 && glideCosts != null && glideCosts.size() > 1 && prefs.bool("swiperetro", true)) {
            String w1 = composing.toString();
            String w1l = w1.toLowerCase();
            String bestW = null; double bestJ = Double.MAX_VALUE, curJ = Double.MAX_VALUE;
            GlideDecoder.Result bestR = null;
            int tried = 0;
            for (java.util.Map.Entry<String, Double> e : glideCosts.entrySet()) {
                if (tried++ >= 3) break;
                GlideDecoder.Result r = keyboard.redecodeLast(e.getKey(), prevWord);
                if (r == null || r.costs.isEmpty()) continue;
                double j = e.getValue() + r.costs.get(0);
                if (e.getKey().equals(w1l)) curJ = j;
                if (j < bestJ) { bestJ = j; bestW = e.getKey(); bestR = r; }
            }
            if (bestW != null && !bestW.equals(w1l) && bestJ < curJ - 0.5) {
                composing.setLength(0);
                composing.append(caseForGlide(bestW));
                ic.setComposingText(composing, 1);
                words = bestR.words;
                chosen = bestR;
            } else if (curJ < Double.MAX_VALUE) {
                GlideDecoder.Result r = keyboard.redecodeLast(w1l, prevWord);   // keep W2 decoded with W1 as context
                if (r != null && !r.words.isEmpty()) { words = r.words; chosen = r; }
            }
        }
        ic.beginBatchEdit();
        if (composing.length() > 0) finishWord(ic, false, null);
        // swipe words get their own space, so you can swipe word after word
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        if (before != null && before.length() > 0) {
            char ch = before.charAt(0);
            if (!Character.isWhitespace(ch) && "([{\"'/@#".indexOf(ch) < 0) ic.commitText(" ", 1);
        }
        String w = caseForGlide(words.get(0));
        glideAlts = new ArrayList<>();
        for (int i = 1; i < words.size(); i++) glideAlts.add(caseForGlide(words.get(i)));
        // remember this swipe so it can be re-checked, learned from and (optionally) recorded
        glideCosts = new java.util.LinkedHashMap<>();
        if (chosen != null) for (int i = 0; i < chosen.words.size() && i < chosen.costs.size(); i++) glideCosts.put(chosen.words.get(i), chosen.costs.get(i));
        glidePath = keyboard.decoder != null ? keyboard.decoder.lastPath() : null;
        glideRaw = keyboard.lastRawPath();
        glideTop = words.get(0);
        glideCtx1 = prevWord; glideCtx2 = prevWord2;
        glidePicked = false;
        composing.setLength(0);
        composing.append(w);
        ic.setComposingText(composing, 1);
        ic.endBatchEdit();
        glideWord = true;
        lastCorrOriginal = null;
        autoSpaced = false;
        updateStrip();
    }

    private boolean offsetsDirty, tapsDirty;
    private final List<float[]> taps = new ArrayList<>();   // tap spot of each letter in `composing`

    /** Tap spots for the current word, if they line up with what's composed. */
    private float[][] currentTaps() {
        if (taps.size() != composing.length() || taps.isEmpty()) return null;
        return taps.toArray(new float[0][]);
    }
    private static final java.util.concurrent.ExecutorService REC = java.util.concurrent.Executors.newSingleThreadExecutor();

    /**
     * Optional swipe recorder (Settings → Swipe typing): saves the path and the word you finally kept, only
     * on this phone, so the swipe engine can be tuned to how YOU swipe. Never in password fields or incognito.
     */
    private void recordSwipe(String kept, boolean deleted) {
        if (!prefs.bool("swiperec", false) || noLearn || isPassword || glideRaw == null) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("kept", deleted ? JSONObjectNull() : kept);
            o.put("deleted", deleted);
            o.put("top", glideTop);
            org.json.JSONArray alts = new org.json.JSONArray();
            if (glideCosts != null) for (String k : glideCosts.keySet()) alts.put(k);
            o.put("cands", alts);
            o.put("prev", glideCtx1 == null ? "" : glideCtx1);
            o.put("prev2", glideCtx2 == null ? "" : glideCtx2);
            org.json.JSONArray pts = new org.json.JSONArray();
            for (int i = 0; i < glideRaw[0].length; i++) {
                org.json.JSONArray p = new org.json.JSONArray();
                p.put(Math.round(glideRaw[0][i] * 1000) / 1000.0); p.put(Math.round(glideRaw[1][i] * 1000) / 1000.0);
                pts.put(p);
            }
            o.put("path", pts);
            if (keyboard.decoder != null) o.put("keys", keyboard.decoder.layoutString());
            final String line = o.toString() + "\n";
            final java.io.File f = new java.io.File(getFilesDir(), "swipes.jsonl");
            REC.execute(() -> {
                try (java.io.FileWriter fw = new java.io.FileWriter(f, true)) { if (f.length() < 20_000_000) fw.write(line); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    private static Object JSONObjectNull() { return org.json.JSONObject.NULL; }

    /** Swap the swiped word for one of the alternatives. */
    private void pickGlideAlt(String alt) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || !glideWord) return;
        String old = composing.toString();
        glidePicked = true;
        glideAlts.remove(alt);
        glideAlts.add(0, old);
        composing.setLength(0);
        composing.append(alt);
        ic.setComposingText(composing, 1);
        lastEditTime = SystemClock.uptimeMillis();
        updateStrip();
    }

    @Override
    public void onText(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (fancyStyle >= 0 && !emojiSearch && s.length() == 1 && s.charAt(0) < 128 && Character.isLetterOrDigit(s.charAt(0))) {
            commitComposing();
            ic.commitText(FancyText.apply(s, fancyStyle), 1);
            updateShift();
            return;
        }
        if (emojiSearch) {
            if (Character.isLetterOrDigit(s.codePointAt(0)) || s.equals(" ")) emojiQuery.append(s.toLowerCase());
            updateStrip();
            return;
        }
        lastEditTime = SystemClock.uptimeMillis();
        if (lang == 2 && s.length() == 1 && Translit.isDevMark(s.charAt(0))) {
            // a vowel sign with no letter before it becomes the full vowel (ा -> आ at the start of a word)
            CharSequence b1 = ic.getTextBeforeCursor(1, 0);
            int prevCp = b1 == null || b1.length() == 0 ? 0 : b1.charAt(0);
            if (!Translit.isConsonant(prevCp)) {
                String ind = Translit.independentFor(s);
                if (ind != null) s = ind;
                else if (prevCp == 0 || Character.isWhitespace(prevCp)) return;   // ं ् etc. need a letter first
            }
        }
        toolbarForced = false;
        boolean wasAutoSpaced = autoSpaced;
        autoSpaced = false;
        if (glideWord && composing.length() > 0) {
            ic.beginBatchEdit();
            finishWord(ic, false, null);
            glideWord = false;
            if (Character.isLetterOrDigit(s.codePointAt(0))) ic.commitText(" ", 1);
            ic.endBatchEdit();
        }
        glideWord = false;
        if (!noSuggest && lang != 2 && isWordChar(s)) {
            lastCorrOriginal = null;
            if (composing.length() == 0) taps.clear();
            // remember exactly where this letter was tapped (for spelling correction)
            if (!Float.isNaN(TapModel.lastX) && s.length() == 1) taps.add(new float[]{TapModel.lastX, TapModel.lastY});
            else taps.add(null);
            TapModel.lastX = Float.NaN;
            composing.append(s);
            ic.setComposingText(composing, 1);
            updateStrip();
            return;
        }
        // Separator / symbol: finish the current word first (with autocorrect for punctuation).
        boolean sentencePunct = s.equals(".") || s.equals(",") || s.equals("!") || s.equals("?") || s.equals(";") || s.equals(":") || s.equals("।");
        ic.beginBatchEdit();
        if (composing.length() > 0) finishWord(ic, sentencePunct && !noAutoCorrect, null);
        if (sentencePunct) {
            // "word ." -> "word." : remove a space we auto-inserted before punctuation
            CharSequence before = ic.getTextBeforeCursor(2, 0);
            if (wasAutoSpaced && before != null && before.length() == 2 && before.charAt(1) == ' '
                    && Character.isLetterOrDigit(before.charAt(0))) {
                // the space came from tapping a suggestion: "word ." becomes "word. "
                ic.deleteSurroundingText(1, 0);
                ic.commitText(s + " ", 1);
            } else ic.commitText(s, 1);
        } else {
            ic.commitText(s, 1);
        }
        ic.endBatchEdit();
        lastCorrOriginal = null;
        if (s.equals(".") || s.equals("!") || s.equals("?") || s.equals("।")) { prevWord = null; prevWord2 = null; }
        if (s.codePointCount(0, s.length()) >= 1 && isEmoji(s)) { prefs.pushRecentEmoji(s); if (!noLearn) stats.emoji(s); }
        updateShift();
        updateStrip();
    }

    private boolean isEmoji(String s) {
        int cp = s.codePointAt(0);
        return cp >= 0x1F000 || (cp >= 0x2600 && cp <= 0x27BF) || (cp >= 0x2190 && cp <= 0x21FF && s.length() > 1)
                || (s.length() > 1 && s.codePointCount(0, s.length()) > 1 && !Character.isLetter(cp));
    }

    /** Commits the word being typed, optionally autocorrected. Returns the committed word. */
    private String finishWord(InputConnection ic, boolean correct, String forced) {
        if (glideWord && glidePath != null && composing.length() > 0) {
            String kept = forced != null ? forced : composing.toString();
            if (!noLearn && keyboard.decoder != null) { keyboard.decoder.learn(kept, glidePath); offsetsDirty = true; }
            recordSwipe(kept, false);
            glidePath = null;
        }
        String typed = composing.toString();
        String out = typed;
        boolean hinglish = lang == 1 && Translit.isRoman(typed);
        if (forced != null) out = forced;
        else if (hinglish) {
            String hi = Translit.best(typed, hiPicks);
            if (hi != null) out = hi;
        } else if (correct && lang == 0) {
            dict.taps = currentTaps();
            String fix = dict.autocorrect(typed, prevWord, prevWord2);
            if (fix != null) out = fix;
        }
        // learn your touch pattern from the word you ended up with
        float[][] tw = currentTaps();
        if (tw != null && !noLearn && !glideWord && out.length() == typed.length()) { TapModel.learn(out, tw); tapsDirty = true; }
        taps.clear();
        ic.setComposingText(out, 1);
        ic.finishComposingText();
        composing.setLength(0);
        if (!out.equals(typed) && forced == null) { lastCorrOriginal = typed; lastCorrReplacement = out; }
        else lastCorrOriginal = null;
        if (!noLearn && lang == 0) dict.learn(out.contains(" ") ? out.substring(out.lastIndexOf(' ') + 1) : out, prevWord, prevWord2);
        gainXp(out, glideWord);
        maybeCelebrate(out);
        if (!noLearn) {
            stats.word(glideWord);
            if (!out.equals(typed) && forced == null && correct && lang == 0) stats.fix();
        }
        prevWord2 = prevWord;
        prevWord = out;
        return out;
    }

    @Override
    public void onKey(int code) {
        InputConnection ic = getCurrentInputConnection();
        lastEditTime = SystemClock.uptimeMillis();
        if (code != Key.SHIFT) autoSpaced = false;
        switch (code) {
            case Key.DELETE: handleDelete(ic); break;
            case Key.SPACE: handleSpace(ic); break;
            case Key.ENTER: handleEnter(ic); break;
            case Key.SYMBOLS: commitComposing(); keyboard.setPage(Layouts.SYM1); break;
            case Key.SYMBOLS2: keyboard.setPage(Layouts.SYM2); break;
            case Key.ALPHA: keyboard.setPage(emojiSearch ? Layouts.ALPHA : alphaPage()); updateShift(); break;
            case Key.EMOJI:
                if (emojiSearch) { endEmojiSearch(true); break; }
                commitComposing(); showPanel(P_EMOJI); break;
            case Key.LANG: if (emojiSearch) endEmojiSearch(false); cycleLang(); break;
        }
    }

    private void commitComposing() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && composing.length() > 0) finishWord(ic, false, null);
    }

    private void handleSpace(InputConnection ic) {
        if (ic == null) return;
        if (emojiSearch) { emojiQuery.append(' '); updateStrip(); return; }
        toolbarForced = false;
        ic.beginBatchEdit();
        long now = SystemClock.uptimeMillis();
        // Business shortcuts: ";pay 1250", ";hours", ";qr"
        if (bizShortcut() != null) {
            if (composing.length() > 0) finishWord(ic, false, null);
            String[] sc = bizShortcut();
            ic.endBatchEdit();
            if (sc != null) runBizShortcut(ic, sc);
            lastSpaceTime = 0;
            updateShift();
            updateStrip();
            return;
        }
        // Quick-text shortcut expansion, e.g. ";upi" + space
        if (snippetForToken() != null) {
            if (composing.length() > 0) finishWord(ic, false, null);
            expandSnippet(ic);
            ic.endBatchEdit();
            lastSpaceTime = 0;
            updateShift();
            updateStrip();
            return;
        }
        if (composing.length() > 0) {
            finishWord(ic, !noAutoCorrect && !glideWord, null);
            glideWord = false;
            ic.commitText(" ", 1);
        } else {
            CharSequence before = ic.getTextBeforeCursor(2, 0);
            if (prefs.doubleSpacePeriod() && now - lastSpaceTime < 1200 && before != null && before.length() == 2
                    && before.charAt(1) == ' ' && (Character.isLetterOrDigit(before.charAt(0)) || Translit.isDevMark(before.charAt(0)))) {
                ic.deleteSurroundingText(1, 0);
                ic.commitText(lang == 0 ? ". " : "। ", 1);
                prevWord = null; prevWord2 = null;
            } else {
                ic.commitText(" ", 1);
            }
        }
        ic.endBatchEdit();
        lastSpaceTime = now;
        updateShift();
        updateStrip();
    }

    private boolean expandSnippet(InputConnection ic) {
        CharSequence before = ic.getTextBeforeCursor(24, 0);
        if (before == null) return false;
        String t = before.toString();
        int sp = Math.max(t.lastIndexOf(' '), t.lastIndexOf('\n'));
        String token = t.substring(sp + 1);
        if (token.length() < 2) return false;
        for (Prefs.Snippet s : prefs.snippets()) {
            if (!s.shortcut.isEmpty() && s.shortcut.equalsIgnoreCase(token)) {
                ic.deleteSurroundingText(token.length(), 0);
                ic.commitText(s.text, 1);
                return true;
            }
        }
        return false;
    }

    // ================================================================= write with AI (on-device)

    @Override
    public void onStartInput(EditorInfo attribute, boolean restarting) {
        super.onStartInput(attribute, restarting);
        // back from the AI sheet: the text box has focus again (even if the keyboard stays hidden)
        if (WriteActivity.pendingResult != null) handler.postDelayed(() -> applyAiResult(0), 120);
    }

    /** Opens the AI sheet with the selected text, or the whole message if nothing is selected. */
    private void openWriteWithAi() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        commitComposing();
        CharSequence sel = ic.getSelectedText(0);
        String text; boolean selection;
        if (sel != null && sel.toString().trim().length() > 0) { text = sel.toString(); selection = true; }
        else {
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            text = et != null && et.text != null ? et.text.toString() : "";
            selection = false;
        }
        if (text.trim().isEmpty()) { toast("Type something first, then tap ✦ to fix or rewrite it"); return; }
        if (text.length() > 1500) { toast("That's long — select the part you want to rewrite"); return; }
        WriteActivity.pendingResult = null;
        Intent i = new Intent(this, WriteActivity.class);
        i.putExtra(WriteActivity.EXTRA_TEXT, text);
        i.putExtra(WriteActivity.EXTRA_SELECTION, selection);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        try { startActivity(i); } catch (Exception e) { toast("Couldn't open Write with AI"); }
    }

    /** Puts the text picked in the AI sheet into the box, once the chat has focus again. */
    private void applyAiResult(int attempt) {
        final String res = WriteActivity.pendingResult, orig = WriteActivity.pendingOriginal;
        if (res == null || orig == null) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) { if (attempt < 5) handler.postDelayed(() -> applyAiResult(attempt + 1), 150); return; }
        boolean done = false;
        ic.beginBatchEdit();
        if (WriteActivity.pendingSelection) {
            CharSequence sel = ic.getSelectedText(0);
            if (sel != null && sel.toString().equals(orig)) { ic.commitText(res, 1); done = true; }
        } else {
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et != null && et.text != null && et.text.toString().equals(orig)) {
                ic.setSelection(0, et.text.length());
                ic.commitText(res, 1);
                done = true;
            }
        }
        ic.endBatchEdit();
        if (done || attempt >= 5) { WriteActivity.pendingResult = null; WriteActivity.pendingOriginal = null; }
        else handler.postDelayed(() -> applyAiResult(attempt + 1), 150);
        if (done) updateStrip();
    }

    /** Shortcut -> word from Android's personal dictionary (e.g. "omw" -> "On my way"). */
    private volatile java.util.Map<String, String> sysShortcuts = new java.util.HashMap<>();

    /** Reads Android's personal dictionary (only the active keyboard is allowed to). */
    private void loadSystemDictionary() {
        new Thread(() -> {
            java.util.Map<String, String> words = new java.util.HashMap<>(), shortcuts = new java.util.HashMap<>();
            try (android.database.Cursor c = getContentResolver().query(android.provider.UserDictionary.Words.CONTENT_URI,
                    new String[]{android.provider.UserDictionary.Words.WORD, android.provider.UserDictionary.Words.SHORTCUT},
                    null, null, null)) {
                if (c == null) return;
                while (c.moveToNext()) {
                    String w = c.getString(0), sc = c.getString(1);
                    if (w == null || w.trim().isEmpty()) continue;
                    w = w.trim();
                    if (sc != null && sc.trim().length() >= 2) shortcuts.put(sc.trim().toLowerCase(), w);
                    else if (!w.contains(" ")) words.put(w.toLowerCase(), w);
                }
            } catch (Exception ignored) { return; }
            sysShortcuts = shortcuts;
            dict.setSystemWords(words);
        }).start();
    }

    private Prefs.Snippet snippetForToken() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return null;
        CharSequence before = ic.getTextBeforeCursor(24, 0);
        if (before == null) return null;
        String t = before.toString() + composing;
        int sp = Math.max(t.lastIndexOf(' '), t.lastIndexOf('\n'));
        String token = t.substring(sp + 1);
        if (token.length() < 2) return null;
        for (Prefs.Snippet s : prefs.snippets())
            if (!s.shortcut.isEmpty() && s.shortcut.equalsIgnoreCase(token)) return s;
        String sys = sysShortcuts.get(token.toLowerCase());
        if (sys != null) return new Prefs.Snippet(sys, sys, token);
        return null;
    }

    private void handleDelete(InputConnection ic) {
        if (ic == null) return;
        if (emojiSearch) {
            if (emojiQuery.length() > 0) emojiQuery.setLength(emojiQuery.length() - 1);
            updateStrip();
            return;
        }
        toolbarForced = false;
        if (glideWord && composing.length() > 0) {
            recordSwipe(null, true);
            glidePath = null;
            glideWord = false;
            composing.setLength(0);
            ic.commitText("", 1);
            updateStrip();
            return;
        }
        glideWord = false;
        if (composing.length() > 0) {
            if (taps.size() == composing.length() && !taps.isEmpty()) taps.remove(taps.size() - 1);
            int cp = composing.codePointBefore(composing.length());
            composing.setLength(composing.length() - Character.charCount(cp));
            if (composing.length() == 0) ic.commitText("", 1);
            else ic.setComposingText(composing, 1);
            updateStrip();
            return;
        }
        // Backspace right after an autocorrection restores what you actually typed.
        if (lastCorrOriginal != null) {
            CharSequence before = ic.getTextBeforeCursor(lastCorrReplacement.length() + 1, 0);
            if (before != null && before.toString().equals(lastCorrReplacement + " ")) {
                ic.deleteSurroundingText(before.length(), 0);
                ic.commitText(lastCorrOriginal, 1);
                if (!noLearn) {
                    dict.rejectCorrection(lastCorrOriginal, lastCorrReplacement);
                    prevWord = lastCorrOriginal;
                    toast("Got it — “" + lastCorrOriginal + "” won't be corrected again");
                }
                lastCorrOriginal = null;
                updateStrip();
                return;
            }
            lastCorrOriginal = null;
        }
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) ic.commitText("", 1);
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        updateShift();
        updateStrip();
    }

    private void handleEnter(InputConnection ic) {
        if (ic == null) return;
        if (emojiSearch) { endEmojiSearch(true); return; }
        commitComposing();
        EditorInfo info = getCurrentInputEditorInfo();
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiLine = (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if ((info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 && action != EditorInfo.IME_ACTION_NONE
                && action != EditorInfo.IME_ACTION_UNSPECIFIED && !(multiLine && action != EditorInfo.IME_ACTION_SEND)) {
            ic.performEditorAction(action);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
        prevWord = null; prevWord2 = null;
        updateShift();
        updateStrip();
    }

    @Override
    public void onCursorMove2D(int dx, int dy, boolean select) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastEditTime = SystemClock.uptimeMillis();
        commitComposing();
        int meta = select ? (KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON) : 0;
        long t = SystemClock.uptimeMillis();
        int hx = dx < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        int vy = dy < 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
        for (int i = 0; i < Math.abs(dy); i++) {
            ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, vy, 0, meta));
            ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, vy, 0, meta));
        }
        for (int i = 0; i < Math.abs(dx); i++) {
            ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, hx, 0, meta));
            ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, hx, 0, meta));
        }
    }

    @Override
    public void onCursorMove(int steps) {
        lastEditTime = SystemClock.uptimeMillis();
        commitComposing();
        int code = steps < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        for (int i = 0; i < Math.abs(steps); i++) sendDownUpKeyEvents(code);
    }

    @Override
    public void onDeleteWords(int count) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastEditTime = SystemClock.uptimeMillis();
        if (composing.length() > 0) { composing.setLength(0); ic.commitText("", 1); count--; }
        if (count <= 0) { updateStrip(); return; }
        CharSequence before = ic.getTextBeforeCursor(400, 0);
        if (before == null) return;
        String t = before.toString();
        int i = t.length();
        for (int n = 0; n < count && i > 0; n++) {
            while (i > 0 && !Character.isLetterOrDigit(t.charAt(i - 1))) i--;
            while (i > 0 && Character.isLetterOrDigit(t.charAt(i - 1))) i--;
        }
        ic.deleteSurroundingText(t.length() - i, 0);
        prevWord = null; prevWord2 = null;
        updateShift();
        updateStrip();
    }

    @Override
    public void onSpaceLongPress() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    @Override
    public void onOneHandedSwap() {
        prefs.setOneHanded(prefs.oneHanded() == 1 ? 2 : 1);
        applySettings();
    }

    @Override
    public void onOneHandedExit() {
        prefs.setOneHanded(0);
        applySettings();
    }

    private void updateShift() {
        if (keyboard == null) return;
        if (keyboard.page() != Layouts.ALPHA || keyboard.shiftState() == KeyboardView.SHIFT_LOCK) return;
        if (lang != 0 && !emojiSearch) { if (keyboard.shiftState() == KeyboardView.SHIFT_ON && composing.length() == 0) keyboard.setShift(KeyboardView.SHIFT_OFF); return; }
        InputConnection ic = getCurrentInputConnection();
        EditorInfo info = getCurrentInputEditorInfo();
        if (ic == null || info == null || noAutoCaps || composing.length() > 0) return;
        int caps = ic.getCursorCapsMode(info.inputType);
        keyboard.setShift(caps != 0 ? KeyboardView.SHIFT_ON : KeyboardView.SHIFT_OFF);
    }

    // ================================================================= feedback

    @Override
    public void feedback(boolean strong) {
        if (prefs.haptics() && vibrator != null && vibrator.hasVibrator()) {
            try {
                if (Build.VERSION.SDK_INT >= 29)
                    vibrator.vibrate(VibrationEffect.createPredefined(strong ? VibrationEffect.EFFECT_HEAVY_CLICK : VibrationEffect.EFFECT_TICK));
                else vibrator.vibrate(VibrationEffect.createOneShot(strong ? 25 : 12, VibrationEffect.DEFAULT_AMPLITUDE));
            } catch (Exception ignored) { }
        }
        if (prefs.sound()) {
            if (prefs.bool("themesound", true)) {
                if (keySounds == null) keySounds = new KeySounds(this);
                keySounds.play(prefs.pack(), strong, 0.55f);
            } else if (audio != null) audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.4f);
        }
    }

    private KeySounds keySounds;

    // ---- a small celebration, at most once a day ("happy birthday", "congratulations", "shaadi mubarak"…)
    private static final java.util.Set<String> CELEBRATE = new java.util.HashSet<>(java.util.Arrays.asList(
            "happy birthday", "happy bday", "hbd", "congratulations", "congrats", "congratulation", "happy anniversary",
            "mubarak", "badhai", "badhaai", "happy diwali", "happy holi", "happy new year", "merry christmas", "eid mubarak"));

    private void maybeCelebrate(String word) {
        if (word == null || isPassword || prefs.incognito() || !prefs.bool("celebrate", true) || keyboard == null) return;
        String w = word.toLowerCase().replaceAll("[^a-z]", "");
        String pair = prevWord == null ? w : prevWord.toLowerCase().replaceAll("[^a-z]", "") + " " + w;
        if (!CELEBRATE.contains(w) && !CELEBRATE.contains(pair)) return;
        String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        if (today.equals(prefs.str("celebrated", ""))) return;
        prefs.setStr("celebrated", today);
        keyboard.celebrate();
    }

    // ================================================================= strip

    private void updateStrip() {
        if (keyboard != null && keyboard.decoder != null) {
            if (composing.length() > 0) keyboard.decoder.setContext(composing.toString().toLowerCase(), prevWord);
            else keyboard.decoder.setContext(prevWord, prevWord2);
        }
        if (strip == null) return;
        List<StripView.Cell> cells = new ArrayList<>();
        if (listening) {
            StripView.Cell mic = StripView.Cell.icon(GlassPainter.IC_MIC, this::stopVoice);
            mic.active = true;
            cells.add(mic);
            cells.add(StripView.Cell.title(partialVoice.isEmpty() ? "Listening… (" + (lang != 0 ? "hi-IN" : prefs.voiceLang()) + ")" : partialVoice));
            cells.add(StripView.Cell.icon(GlassPainter.IC_CLOSE, this::stopVoice));
            strip.setCells(cells);
            return;
        }
        if (emojiSearch) {
            cells.add(StripView.Cell.icon(GlassPainter.IC_CLOSE, () -> endEmojiSearch(true)));
            String q = emojiQuery.toString();
            List<String> res = EmojiWords.search(q, 6);
            StripView.Cell qc = StripView.Cell.chip(GlassPainter.IC_SEARCH, q.isEmpty() ? "Search emoji" : q, null);
            qc.active = true;
            cells.add(qc);
            if (!q.isEmpty() && res.isEmpty()) cells.add(StripView.Cell.title("No match"));
            for (String e : res) { final String em = e; cells.add(StripView.Cell.word(em, false, () -> insertEmoji(em))); }
            strip.setCells(cells);
            return;
        }
        if (panel != P_NONE) { panelHeader(cells); strip.setCells(cells); return; }
        if (fancyPicker) {
            cells.add(StripView.Cell.icon(GlassPainter.IC_CLOSE, () -> { fancyPicker = false; updateStrip(); }));
            if (fancyStyle >= 0) cells.add(StripView.Cell.word("Plain", false, () -> setFancy(-1)));
            for (int i = 0; i < FancyText.NAMES.length; i++) {
                final int st = i;
                StripView.Cell c = StripView.Cell.word(FancyText.apply(FancyText.NAMES[i], i), false, () -> setFancy(st));
                if (i == fancyStyle) c.active = true;
                cells.add(c);
            }
            strip.setCells(cells);
            return;
        }
        if (fancyStyle >= 0) {
            StripView.Cell on = StripView.Cell.chip(GlassPainter.IC_FONT, FancyText.apply(FancyText.NAMES[fancyStyle], fancyStyle) + " on · change", () -> { fancyPicker = true; updateStrip(); });
            on.active = true;
            cells.add(on);
            cells.add(StripView.Cell.icon(GlassPainter.IC_CLOSE, () -> setFancy(-1)));
            strip.setCells(cells);
            return;
        }

        InputConnection ic = getCurrentInputConnection();
        CharSequence before = ic != null ? ic.getTextBeforeCursor(60, 0) : null;

        // 1. Inline maths: "250*12=" -> tap to insert 3000
        String math = Calc.inlineResult(before == null ? null : before.toString() + composing);
        if (math != null) {
            cells.add(orb(this::forceToolbar));
            final String res = math;
            cells.add(StripView.Cell.chip(GlassPainter.IC_CALC, "= " + Calc.format(Double.parseDouble(res), true), () -> {
                commitComposing();
                InputConnection c2 = getCurrentInputConnection();
                if (c2 != null) c2.commitText(res, 1);
                updateStrip();
            }));
            strip.setCells(cells);
            return;
        }

        // 1b. Business shortcut typed -> chip
        String[] bs = bizShortcut();
        if (bs != null) {
            cells.add(orb(this::forceToolbar));
            String label = bs[0].equals("pay") ? (bs[1].isEmpty() ? "UPI payment details" : "Payment request for ₹" + Calc.format(Double.parseDouble(bs[1]), true))
                    : bs[0].equals("hours") ? "Shop hours & location" : bs[0].equals("price") ? "Your price list" : "Payment QR code";
            final String[] fs = bs;
            StripView.Cell ch = StripView.Cell.chip(bs[0].equals("hours") ? GlassPainter.IC_CLOCK : GlassPainter.IC_RUPEE, label + " — tap or space", () -> {
                InputConnection c2 = getCurrentInputConnection();
                if (c2 == null) return;
                if (composing.length() > 0) finishWord(c2, false, null);
                runBizShortcut(c2, fs);
                updateStrip();
            });
            ch.active = true;
            cells.add(ch);
            strip.setCells(cells);
            return;
        }

        // 2. Quick-text shortcut typed -> chip to expand
        Prefs.Snippet sn = snippetForToken();
        if (sn != null) {
            cells.add(orb(this::forceToolbar));
            cells.add(StripView.Cell.chip(GlassPainter.IC_SNIPPET, sn.title + " — tap or press space", () -> {
                commitComposing();
                InputConnection c2 = getCurrentInputConnection();
                if (c2 != null) expandSnippet(c2);
                updateStrip();
            }));
            strip.setCells(cells);
            return;
        }

        // 3a. Recently copied image -> paste chip
        if (composing.length() == 0 && lastClipImg != null && !isPassword && !toolbarForced
                && SystemClock.uptimeMillis() - lastClipTime < 60000) {
            cells.add(orb(this::forceToolbar));
            final String img = lastClipImg;
            StripView.Cell pc = StripView.Cell.chip(GlassPainter.IC_PASTE, "Paste copied image", () -> {
                lastClipImg = null;
                sendClipImage(img);
                updateStrip();
            });
            pc.active = true;
            cells.add(pc);
            cells.add(StripView.Cell.icon(GlassPainter.IC_CLOSE, () -> { lastClipImg = null; updateStrip(); }));
            strip.setCells(cells);
            return;
        }

        // 3. Recently copied text -> paste chip (like Gboard, but we keep history forever)
        boolean recentClip = lastClipText != null && SystemClock.uptimeMillis() - lastClipTime < 60000 && !isPassword;
        if (composing.length() == 0 && recentClip && !toolbarForced) {
            cells.add(orb(this::forceToolbar));
            final String clip = lastClipText;
            StripView.Cell pc = StripView.Cell.chip(GlassPainter.IC_PASTE, clip.replace('\n', ' '), () -> {
                InputConnection c2 = getCurrentInputConnection();
                if (c2 != null) c2.commitText(clip, 1);
                lastClipText = null;
                updateStrip();
            });
            cells.add(pc);
            // a customer's question you copied → one-tap replies
            List<Business.Reply> replies = Business.replyIdeas(prefs, clip);
            for (int ri = 0; ri < replies.size() && ri < (lastClipFound.isEmpty() ? 2 : 1); ri++) {
                final Business.Reply rp = replies.get(ri);
                StripView.Cell rc = StripView.Cell.chip(rp.icon, rp.label, () -> {
                    InputConnection c2 = getCurrentInputConnection();
                    if (c2 != null) { commitComposing(); c2.commitText(rp.text, 1); }
                    lastClipText = null;
                    updateStrip();
                });
                rc.active = true;
                cells.add(rc);
            }
            if (!lastClipFound.isEmpty()) {
                // spotted a phone / GSTIN / pincode / UPI / amount in what you copied
                Business.Found f = lastClipFound.get(0);
                String more = lastClipFound.size() > 1 ? "  +" + (lastClipFound.size() - 1) : "";
                StripView.Cell dc = StripView.Cell.chip(iconFor(f.type), f.shortLabel() + more, () -> showPanel(P_DETECT));
                dc.active = true;
                cells.add(dc);
            }
            cells.add(StripView.Cell.icon(GlassPainter.IC_CLOSE, () -> { lastClipText = null; updateStrip(); }));
            strip.setCells(cells);
            return;
        }

        // 3b. Swipe typing: live guess while swiping, alternatives after
        if (keyboard.isGliding() && glidePreview != null) {
            cells.add(orb(this::forceToolbar));
            if (glidePreview.isEmpty()) cells.add(StripView.Cell.title("…"));
            else {
                String g = caseForGlide(glidePreview.get(0));
                if (glidePreview.size() > 1) cells.add(StripView.Cell.word(caseForGlide(glidePreview.get(1)), false, null));
                cells.add(StripView.Cell.word(g, true, null));
                if (glidePreview.size() > 2) cells.add(StripView.Cell.word(caseForGlide(glidePreview.get(2)), false, null));
            }
            strip.setCells(cells);
            return;
        }
        if (glideWord && composing.length() > 0) {
            cells.add(orb(this::forceToolbar));
            String cur = composing.toString();
            List<String> alts = glideAlts;
            if (alts.size() > 0) { final String a0 = alts.get(0); cells.add(StripView.Cell.word(a0, false, () -> pickGlideAlt(a0))); }
            cells.add(StripView.Cell.word(cur, true, () -> {
                InputConnection c2 = getCurrentInputConnection();
                if (c2 == null) return;
                finishWord(c2, false, null);
                glideWord = false;
                c2.commitText(" ", 1);
                autoSpaced = true;
                updateStrip();
            }));
            if (alts.size() > 1) { final String a1 = alts.get(1); cells.add(StripView.Cell.word(a1, false, () -> pickGlideAlt(a1))); }
            strip.setCells(cells);
            return;
        }

        // 4a. Hinglish: the Hindi spellings, with what you typed on the left
        if (!noSuggest && lang == 1 && composing.length() > 0 && !toolbarForced && Translit.isRoman(composing.toString())) {
            String typed = composing.toString();
            List<String> hi = Translit.candidates(typed, hiPicks);
            cells.add(orb(this::forceToolbar));
            cells.add(StripView.Cell.word(typed, hi.isEmpty() || hi.get(0).equals(typed), () -> pickSuggestion(typed)));
            int shown = 0;
            for (int i = 0; i < hi.size() && shown < 3; i++) {
                final String h = hi.get(i);
                if (h.equals(typed)) continue;
                cells.add(StripView.Cell.word(h, shown == 0 && !hi.get(0).equals(typed), () -> pickSuggestion(h)));
                shown++;
            }
            String[] em = EmojiWords.forWord(typed);
            if (em.length > 0) {
                final String e0 = em[0];
                if (cells.size() >= 5) cells.remove(cells.size() - 1);
                cells.add(StripView.Cell.word(e0, false, () -> wordThenEmoji(e0)));
            }
            strip.setCells(cells);
            return;
        }

        // 4. Word suggestions while typing
        if (!noSuggest && composing.length() > 0 && !toolbarForced) {
            String typed = composing.toString();
            dict.taps = currentTaps();
            List<String> sug = dict.suggest(typed, prevWord, prevWord2);
            cells.add(orb(this::forceToolbar));
            String best = sug.isEmpty() ? typed : sug.get(0);
            boolean willCorrect = !noAutoCorrect && dict.autocorrect(typed, prevWord, prevWord2) != null;
            List<String> order = new ArrayList<>();
            List<Boolean> primary = new ArrayList<>();
            if (willCorrect) {
                order.add("“" + typed + "”"); primary.add(false);
                order.add(best); primary.add(true);
                for (String s : sug) if (order.size() < 4 && !s.equals(best)) { order.add(s); primary.add(false); }
            } else {
                String second = null;
                for (String s : sug) if (!s.equals(typed)) { second = s; break; }
                if (second != null) { order.add(second); primary.add(false); }
                order.add(typed); primary.add(true);
                for (String s : sug) if (order.size() < 4 && !s.equals(typed) && !s.equals(second)) { order.add(s); primary.add(false); }
            }
            String[] em = EmojiWords.forWord(typed);
            if (em.length > 0) {
                // offer an emoji in the last slot (never in place of the main suggestion)
                while (order.size() >= 4 && !primary.get(order.size() - 1)) { order.remove(order.size() - 1); primary.remove(primary.size() - 1); break; }
            }
            for (int i = 0; i < order.size(); i++) {
                String label = order.get(i);
                final String word = label.startsWith("“") ? typed : label;
                cells.add(StripView.Cell.word(label, primary.get(i), () -> pickSuggestion(word)));
            }
            if (em.length > 0) { final String e0 = em[0]; cells.add(StripView.Cell.word(e0, false, () -> wordThenEmoji(e0))); }
            strip.setCells(cells);
            return;
        }

        // 5. Next-word predictions after a space
        boolean atGap = before == null || before.length() == 0
                || Character.isWhitespace(before.charAt(before.length() - 1));
        if (!noSuggest && lang == 0 && composing.length() == 0 && !toolbarForced && atGap) {
            List<String> pred = dict.predict(prevWord2, prevWord);
            if (!pred.isEmpty() && pred.size() < 4) {
                String[] fill = prevWord == null ? new String[]{"I", "The", "I'm", "I'll", "Hi", "Thank"}
                        : new String[]{"the", "and", "to", "a", "is", "for"};
                for (String f : fill) {
                    if (pred.size() >= 4) break;
                    boolean dup = false;
                    for (String x : pred) if (x.equalsIgnoreCase(f)) dup = true;
                    if (!dup) pred.add(f);
                }
            }
            // a question that looks finished ("how are you", "kab aaoge") → offer "?"
            List<String> sentNow = sentenceSoFar();
            if (sentNow.size() >= 3 && QUESTION_STARTS.contains(sentNow.get(0)) && !OPEN_ENDS.contains(sentNow.get(sentNow.size() - 1))) {
                boolean has = false;
                for (String x : pred) if (x.equals("?")) has = true;
                if (!has) pred.add(Math.min(1, pred.size()), "?");
            }
            // whole phrase: your habits first, then your quick texts and common shop / chat phrases
            String phrase = dict.personalPhrase(prevWord2, prevWord);
            if (phrase == null && prevWord != null) {
                List<String> snipTexts = new ArrayList<>();
                for (Prefs.Snippet sp1 : prefs.snippets()) snipTexts.add(sp1.text);
                phrase = phrases.continueFrom(sentenceSoFar(), snipTexts);
            }
            // emoji that fits what you just wrote ("happy birthday" → 🎂)
            String emo = null;
            if (prevWord != null) {
                String[] e2 = prevWord2 != null ? EmojiWords.forWord(prevWord2.toLowerCase() + " " + prevWord.toLowerCase()) : new String[0];
                String[] e1 = e2.length > 0 ? e2 : EmojiWords.forWord(prevWord.toLowerCase());
                if (e1.length > 0) emo = e1[0];
            }
            if (!pred.isEmpty() || phrase != null) {
                cells.add(orb(this::forceToolbar));
                int room = 4;
                if (phrase != null) {
                    final String ph = phrase;
                    StripView.Cell pc = StripView.Cell.chip(0, ph, () -> pickPhrase(ph));
                    pc.weight = 2.2f;
                    cells.add(pc);
                    room = 2;
                }
                if (emo != null) room--;
                for (int i = 0; i < pred.size() && i < room; i++) {
                    final String w = pred.get(i);
                    cells.add(StripView.Cell.word(w, i == 0 && phrase == null, () -> pickPrediction(w)));
                }
                if (emo != null) { final String e0 = emo; cells.add(StripView.Cell.word(e0, false, () -> wordThenEmoji(e0))); }
                strip.setCells(cells);
                return;
            }
        }

        // 6. Toolbar
        if (levelUpUntil > SystemClock.uptimeMillis() && prefs.pack() == 1) {
            StripView.Cell lu = StripView.Cell.chip(GlassPainter.IC_SPARKLE, "LEVEL UP  ·  LV " + level(prefs.integer("xp", 0)), () -> showPanel(P_STATS));
            lu.active = true;
            cells.add(lu);
            strip.setCells(cells);
            return;
        }
        if (prefs.pack() == 0 && prefs.darkGlass()) {
            // the AI orb stays at the start of the bar, even in toolbar mode
            cells.add(orb(() -> { toolbarForced = false; updateStrip(); }));
        }
        if (prefs.pack() == 1) {
            int xp = prefs.integer("xp", 0), lv = level(xp);
            StripView.Cell hud = new StripView.Cell();
            hud.text = "LV " + lv;
            hud.hud = (xp - totalXp(lv)) / (float) xpToNext(lv);
            hud.fixedW = 66 * dp;
            hud.action = () -> showPanel(P_STATS);
            cells.add(hud);
        }
        if (toolbarMore) {
            // second page: things you reach for less often
            cells.add(StripView.Cell.icon(GlassPainter.IC_LEFT, () -> { toolbarMore = false; updateStrip(); }));
            cells.add(StripView.Cell.icon(GlassPainter.IC_CALC, () -> { toolbarMore = false; showPanel(P_CALC); }));
            cells.add(StripView.Cell.icon(GlassPainter.IC_EDIT, () -> { toolbarMore = false; showPanel(P_EDIT); }));
            cells.add(StripView.Cell.icon(GlassPainter.IC_ONEHAND, () -> {
                toolbarMore = false;
                prefs.setOneHanded(prefs.oneHanded() == 0 ? 2 : 0);
                applySettings();
            }));
            cells.add(StripView.Cell.icon(GlassPainter.IC_RESIZE, () -> { toolbarMore = false; resizeAcc = 0; showPanel(P_NONE); keyboard.startResize(); }));
            cells.add(StripView.Cell.icon(GlassPainter.IC_STATS, () -> { toolbarMore = false; showPanel(P_STATS); }));
            cells.add(StripView.Cell.icon(GlassPainter.IC_GEAR, () -> { toolbarMore = false; openSettings(null); }));
            strip.setCells(cells);
            return;
        }
        cells.add(StripView.Cell.icon(GlassPainter.IC_CLIP, () -> showPanel(P_CLIP)));
        if (Build.VERSION.SDK_INT >= 26 && !isPassword) cells.add(StripView.Cell.icon(GlassPainter.IC_SPARKLE, this::openWriteWithAi));
        cells.add(StripView.Cell.icon(GlassPainter.IC_STICKER, () -> showPanel(P_MEDIA)));
        cells.add(StripView.Cell.icon(GlassPainter.IC_FONT, () -> { fancyPicker = true; updateStrip(); }));
        cells.add(StripView.Cell.icon(GlassPainter.IC_SNIPPET, () -> showPanel(P_SNIP)));
        cells.add(StripView.Cell.icon(GlassPainter.IC_SHOP, () -> showPanel(P_BIZ)));
        cells.add(StripView.Cell.icon(GlassPainter.IC_MIC, this::startVoice));
        cells.add(StripView.Cell.icon(GlassPainter.IC_GRID, () -> { toolbarMore = true; updateStrip(); }));
        strip.setCells(cells);
    }

    /** The toolbar's second page (calculator, edit, one-handed, resize, stats, settings). */
    private boolean toolbarMore;

    private void requestHideSelf0() { requestHideSelf(0); }

    // ================================================================= business tools

    private boolean bizReady() {
        if (Business.upi(prefs).isEmpty()) {
            toast("Add your UPI ID and business name first");
            openSettings("business");
            return false;
        }
        return true;
    }

    private void requestPayment(double amount) {
        if (!bizReady()) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        commitComposing();
        ic.commitText(Business.paymentText(prefs, amount), 1);
        requestedAmount = amount;
        if (acceptsImages()) sendPaymentQr(amount);   // attach the scannable QR right away
        updateStrip();
    }

    private boolean acceptsImages() {
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei == null || ei.contentMimeTypes == null) return false;
        for (String mt : ei.contentMimeTypes) if (android.content.ClipDescription.compareMimeTypes("image/png", mt)) return true;
        return false;
    }

    /** Makes the payment QR card and drops it into the chat (or opens the share sheet). */
    private void sendPaymentQr(double amount) {
        if (!bizReady()) return;
        try {
            java.io.File dir = new java.io.File(getCacheDir(), "share");
            dir.mkdirs();
            java.io.File[] old = dir.listFiles();
            if (old != null) for (java.io.File f : old) f.delete();
            String name = "upi_qr_" + System.currentTimeMillis() + ".png";
            java.io.File out = new java.io.File(dir, name);
            Bitmap card = Business.qrCard(prefs, amount, dp);
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) { card.compress(Bitmap.CompressFormat.PNG, 100, fo); }
            commitImage(name, "image/png", "Payment QR");
        } catch (Exception e) {
            toast("Couldn't make the QR code");
        }
    }

    /** Puts an image from cache/share into the chat, or opens the share sheet if this app can't take it. */
    private void commitImage(String name, String mime, String label) {
        android.net.Uri uri = ShareProvider.uriFor(name);
        EditorInfo ei = getCurrentInputEditorInfo();
        InputConnection ic = getCurrentInputConnection();
        boolean accepts = false;
        if (ei != null && ei.contentMimeTypes != null)
            for (String mt : ei.contentMimeTypes) if (android.content.ClipDescription.compareMimeTypes(mime, mt)) accepts = true;
        if (accepts && ic != null) {
            commitComposing();
            android.view.inputmethod.InputContentInfo info = new android.view.inputmethod.InputContentInfo(uri,
                    new android.content.ClipDescription(label, new String[]{mime}));
            if (ic.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)) return;
        }
        // this app doesn't take images from keyboards: open the share sheet instead
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(send, "Share " + label.toLowerCase());
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(chooser);
    }

    /** Sends a sticker (as WebP when the app takes stickers, else PNG) or a GIF. */
    private void sendMedia(java.io.File src) {
        try {
            EditorInfo ei = getCurrentInputEditorInfo();
            java.util.List<String> accepts = new java.util.ArrayList<>();
            if (ei != null && ei.contentMimeTypes != null) accepts.addAll(java.util.Arrays.asList(ei.contentMimeTypes));
            java.io.File dir = new java.io.File(getCacheDir(), "share");
            dir.mkdirs();
            java.io.File[] old = dir.listFiles();
            if (old != null) for (java.io.File f : old) f.delete();
            String mime, name;
            if (Media.isGif(src)) {
                mime = "image/gif"; name = src.getName();
                copyFile(src, new java.io.File(dir, name));
            } else {
                boolean webp = false;
                for (String a : accepts) if (a.startsWith("image/webp") || a.equals("image/*")) webp = true;
                if (webp && Build.VERSION.SDK_INT >= 30) {
                    mime = accepts.contains("image/webp.wasticker") ? "image/webp.wasticker" : "image/webp";
                    name = src.getName().replace(".png", ".webp");
                    Bitmap b = android.graphics.BitmapFactory.decodeFile(src.getPath());
                    try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(dir, name))) {
                        b.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, o);
                    }
                } else {
                    mime = "image/png"; name = src.getName();
                    copyFile(src, new java.io.File(dir, name));
                }
            }
            commitImage(name, mime, Media.isGif(src) ? "GIF" : "Sticker");
        } catch (Exception e) {
            toast("Couldn't send that");
        }
    }

    private static void copyFile(java.io.File a, java.io.File b) throws java.io.IOException {
        try (java.io.InputStream in = new java.io.FileInputStream(a); java.io.OutputStream os = new java.io.FileOutputStream(b)) {
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }

    /** Sends a copied image saved in files/clipimg. */
    private void sendClipImage(String fileName) {
        try {
            java.io.File src = new java.io.File(new java.io.File(getFilesDir(), "clipimg"), fileName);
            if (!src.exists()) { toast("That image is no longer saved"); return; }
            java.io.File dir = new java.io.File(getCacheDir(), "share");
            dir.mkdirs();
            java.io.File[] old = dir.listFiles();
            if (old != null) for (java.io.File f : old) f.delete();
            java.io.File out = new java.io.File(dir, fileName);
            try (java.io.InputStream in = new java.io.FileInputStream(src);
                 java.io.OutputStream os = new java.io.FileOutputStream(out)) {
                byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            commitImage(fileName, ShareProvider.mimeFor(fileName), "Image");
        } catch (Exception e) {
            toast("Couldn't paste the image");
        }
    }

    private Bitmap clipThumb(String fileName) {
        Bitmap b = clipThumbs.get(fileName);
        if (b != null) return b;
        try {
            String path = new java.io.File(new java.io.File(getFilesDir(), "clipimg"), fileName).getPath();
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(path, o);
            int side = Math.max(o.outWidth, o.outHeight), sample = 1;
            while (side / (sample * 2) >= 240) sample *= 2;
            o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            b = android.graphics.BitmapFactory.decodeFile(path, o);
            if (b != null) clipThumbs.put(fileName, b);
        } catch (Exception ignored) { }
        return b;
    }

    /** ";pay 1250", ";pay", ";hours", ";qr" right before the cursor -> {kind, amount}. */
    private String[] bizShortcut() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return null;
        CharSequence before = ic.getTextBeforeCursor(30, 0);
        if (before == null) return null;
        String t = before.toString() + composing;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:^|\\s);(pay|hours|qr|price|prices|rates)(?:\\s*([\\d,]+(?:\\.\\d{1,2})?))?$",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(t);
        if (!m.find()) return null;
        String kind = m.group(1).toLowerCase(), amt = m.group(2) == null ? "" : m.group(2).replace(",", "");
        if (kind.equals("prices") || kind.equals("rates")) kind = "price";
        if ((kind.equals("hours") || kind.equals("price")) && !amt.isEmpty()) return null;
        if (kind.equals("price") && prefs.products().isEmpty()) return null;
        return new String[]{kind, amt, String.valueOf(t.length() - m.start() - (Character.isWhitespace(t.charAt(m.start())) ? 1 : 0))};
    }

    private void runBizShortcut(InputConnection ic, String[] sc) {
        int len = Integer.parseInt(sc[2]);
        if (sc[0].equals("price")) {
            ic.deleteSurroundingText(len, 0);
            ic.commitText(Business.priceListText(prefs, prefs.products()), 1);
            return;
        }
        if (sc[0].equals("hours")) {
            ic.deleteSurroundingText(len, 0);
            ic.commitText(Business.hoursText(prefs, java.util.Calendar.getInstance()), 1);
            return;
        }
        if (!bizReady()) return;
        double amt = sc[1].isEmpty() ? 0 : Double.parseDouble(sc[1]);
        ic.deleteSurroundingText(len, 0);
        if (sc[0].equals("qr")) { sendPaymentQr(amt); return; }
        ic.commitText(Business.paymentText(prefs, amt), 1);
        if (acceptsImages()) sendPaymentQr(amt);
    }

    private static int iconFor(int type) {
        switch (type) {
            case Business.PHONE: return GlassPainter.IC_PHONE;
            case Business.GSTIN: return GlassPainter.IC_CHECK;
            case Business.PINCODE: return GlassPainter.IC_MAP;
            case Business.UPI: return GlassPainter.IC_RUPEE;
            case Business.AMOUNT: return GlassPainter.IC_CALC;
            default: return GlassPainter.IC_SEND;
        }
    }

    private void refreshDetected() {
        List<CardList.Card> cards = new ArrayList<>();
        for (Business.Found f : lastClipFound) {
            CardList.Card c = new CardList.Card();
            c.title = f.title();
            c.tag = f;
            switch (f.type) {
                case Business.PHONE:
                    c.body = "Call · WhatsApp chat · Save contact";
                    c.icons = new int[]{GlassPainter.IC_PHONE, GlassPainter.IC_SEND, GlassPainter.IC_CONTACT};
                    break;
                case Business.GSTIN:
                    c.body = f.note;
                    c.icons = new int[]{GlassPainter.IC_COPY};
                    break;
                case Business.PINCODE:
                    c.body = "Open this area in Maps";
                    c.icons = new int[]{GlassPainter.IC_MAP};
                    break;
                case Business.UPI:
                    c.body = "Pay this UPI ID from your UPI app";
                    c.icons = new int[]{GlassPainter.IC_RUPEE};
                    break;
                case Business.AMOUNT:
                    c.body = "Work with it in the calculator, or send a payment request";
                    c.icons = new int[]{GlassPainter.IC_CALC, GlassPainter.IC_QR};
                    break;
                default:
                    c.body = "Write an email";
                    c.icons = new int[]{GlassPainter.IC_SEND};
            }
            cards.add(c);
        }
        clipList.setCards(cards, "Nothing useful found in the copied text");
    }

    private void launch(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("No app found for that");
        }
    }

    private void detectedAction(Business.Found f, int icon) {
        switch (f.type) {
            case Business.PHONE:
                if (icon == GlassPainter.IC_PHONE) launch(new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:+91" + f.value)));
                else if (icon == GlassPainter.IC_SEND) launch(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/91" + f.value)));
                else {
                    Intent add = new Intent(android.provider.ContactsContract.Intents.Insert.ACTION);
                    add.setType(android.provider.ContactsContract.RawContacts.CONTENT_TYPE);
                    add.putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, "+91" + f.value);
                    launch(add);
                }
                break;
            case Business.GSTIN: {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.commitText("PAN " + f.value.substring(2, 12), 1);
                break;
            }
            case Business.PINCODE:
                launch(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + f.value + ", India")));
                break;
            case Business.UPI:
                launch(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("upi://pay?pa=" + android.net.Uri.encode(f.value, "@.") + "&cu=INR")));
                break;
            case Business.AMOUNT:
                if (icon == GlassPainter.IC_CALC) {
                    calcExpr = f.value; calcCursor = calcExpr.length(); calcHistory = "From copied text"; calcJustEvaluated = false;
                    showPanel(P_CALC);
                } else if (bizReady()) {
                    requestPayment(Double.parseDouble(f.value));
                    showPanel(P_NONE);
                }
                break;
            default:
                launch(new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + f.value)));
        }
    }

    // ================================================================= typing XP (Shadow Realm HUD)

    private long levelUpUntil;

    private static int xpToNext(int lv) { return 20 + lv * 12; }

    private static int totalXp(int lv) {
        int t = 0;
        for (int i = 1; i < lv; i++) t += xpToNext(i);
        return t;
    }

    private static int level(int xp) {
        int lv = 1;
        while (xp >= totalXp(lv + 1) && lv < 999) lv++;
        return lv;
    }

    private static String rank(int lv) {
        if (lv >= 60) return "Legend";
        if (lv >= 40) return "Grandmaster";
        if (lv >= 25) return "Master";
        if (lv >= 12) return "Expert";
        if (lv >= 5) return "Adept";
        return "Novice";
    }

    private void gainXp(String word, boolean swiped) {
        if (word == null || word.isEmpty() || isPassword) return;
        int gain = 1 + (word.length() >= 6 ? 1 : 0) + (swiped ? 1 : 0);
        int before = prefs.integer("xp", 0);
        int after = before + gain;
        prefs.setInt("xp", after);
        prefs.setInt("statWords", prefs.integer("statWords", 0) + 1);
        if (swiped) prefs.setInt("statSwipes", prefs.integer("statSwipes", 0) + 1);
        String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        if (!today.equals(prefs.str("statDay", ""))) { prefs.setStr("statDay", today); prefs.setInt("statToday", 0); }
        prefs.setInt("statToday", prefs.integer("statToday", 0) + 1);
        if (level(after) > level(before) && prefs.pack() == 1) {
            levelUpUntil = SystemClock.uptimeMillis() + 2400;
            feedback(true);
            if (strip != null) strip.postDelayed(this::updateStrip, 2500);
        }
    }

    private void refreshStats() {
        int xp = prefs.integer("xp", 0), lv = level(xp);
        List<CardList.Card> cards = new ArrayList<>();
        stats.flush();
        CardList.Card m = new CardList.Card();
        m.title = stats.monthName() + " in typing";
        int pct = stats.words == 0 ? 0 : Math.round(100f * stats.swiped / stats.words);
        m.body = String.format(java.util.Locale.ENGLISH, "%,d words · %d%% swiped · typed on %d days\nAutocorrect saved you %,d times — about %d min saved",
                stats.words, pct, stats.daysTyped(), stats.fixes, stats.minutesSaved());
        cards.add(m);
        List<java.util.Map.Entry<String, Integer>> top = stats.topEmoji(5);
        if (!top.isEmpty()) {
            CardList.Card em = new CardList.Card();
            em.title = "Your emoji";
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, Integer> e : top) sb.append(e.getKey()).append(" ×").append(e.getValue()).append("   ");
            em.body = sb.toString().trim();
            cards.add(em);
        }
        CardList.Card all = new CardList.Card();
        all.title = "All time";
        all.body = String.format(java.util.Locale.ENGLISH, "%,d words since you started counting · %,d autocorrect saves", stats.allWords, stats.allFixes);
        cards.add(all);
        if (prefs.pack() != 1) { clipList.setCards(cards, ""); return; }
        CardList.Card a = new CardList.Card();
        a.title = "Level " + lv + "  ·  " + rank(lv);
        a.body = (xp - totalXp(lv)) + " / " + xpToNext(lv) + " XP to level " + (lv + 1) + "\nTotal XP " + xp;
        cards.add(a);
        CardList.Card b = new CardList.Card();
        b.title = "Words";
        b.body = prefs.integer("statToday", 0) + " today  ·  " + prefs.integer("statWords", 0) + " all time";
        cards.add(b);
        CardList.Card d = new CardList.Card();
        d.title = "Swiped words";
        d.body = prefs.integer("statSwipes", 0) + " (swipes earn bonus XP, long words too)";
        cards.add(d);
        clipList.setCards(cards, "");
    }

    private void forceToolbar() {
        toolbarForced = true;
        updateStrip();
    }

    private void pickSuggestion(String word) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        String typedNow = composing.toString();
        if (lang == 1 && Translit.isRoman(typedNow) && !noLearn) {
            String key = typedNow.toLowerCase() + "\u0001" + word;
            hiPicks.put(key, (hiPicks.containsKey(key) ? hiPicks.get(key) : 0) + 3);
            prefs.saveHiPicks(hiPicks);
        }
        // tapping your own spelling instead of the correction we were about to make: remember that
        if (!noLearn && lang == 0 && !noAutoCorrect && word.equals(typedNow)) {
            String fix = dict.autocorrect(typedNow, prevWord, prevWord2);
            if (fix != null && !fix.equals(typedNow)) dict.rejectCorrection(typedNow, null);
        }
        ic.beginBatchEdit();
        finishWord(ic, false, word);
        lastCorrOriginal = null;
        ic.commitText(" ", 1);
        ic.endBatchEdit();
        lastEditTime = lastSpaceTime = SystemClock.uptimeMillis();
        autoSpaced = true;
        updateShift();
        updateStrip();
    }

    private final Phrases phrases = new Phrases();
    private static final java.util.Set<String> QUESTION_STARTS = new java.util.HashSet<>(java.util.Arrays.asList(
            "what", "why", "how", "where", "when", "who", "which", "whose", "can", "could", "would", "will", "should", "do", "does",
            "did", "is", "are", "am", "was", "were", "shall", "may", "have", "has", "kya", "kab", "kaha", "kahan", "kyun", "kyu",
            "kaise", "kitne", "kitna", "kitni", "kaun", "kidhar"));
    /** Words a sentence can't sensibly end on. */
    private static final java.util.Set<String> OPEN_ENDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "a", "an", "to", "of", "and", "or", "my", "your", "our", "their", "his", "her", "its", "in", "on", "at", "for",
            "with", "from", "by", "is", "are", "was", "were", "be", "will", "can", "do", "does", "did",
            "if", "but", "so", "that", "this", "ka", "ki", "ke", "ko", "se", "me", "mein", "aur"));

    /** Words of the sentence being written (lowercase), for phrase matching. */
    private List<String> sentenceSoFar() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return new ArrayList<>();
        CharSequence cs = ic.getTextBeforeCursor(160, 0);
        if (cs == null) return new ArrayList<>();
        String s = cs.toString();
        int cut = Math.max(Math.max(s.lastIndexOf('.'), s.lastIndexOf('?')), Math.max(s.lastIndexOf('!'), s.lastIndexOf('\n')));
        return Phrases.words(s.substring(cut + 1));
    }

    private void pickPhrase(String phrase) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.commitText(phrase + " ", 1);
        List<String> ws = Phrases.words(phrase);
        if (!noLearn) for (String w : ws) { dict.learn(w, prevWord, prevWord2); prevWord2 = prevWord; prevWord = w; }
        else if (!ws.isEmpty()) { prevWord2 = ws.size() > 1 ? ws.get(ws.size() - 2) : prevWord; prevWord = ws.get(ws.size() - 1); }
        String t = phrase.trim();
        if (t.endsWith(".") || t.endsWith("?") || t.endsWith("!")) { prevWord = null; prevWord2 = null; }
        lastEditTime = lastSpaceTime = SystemClock.uptimeMillis();
        autoSpaced = true;
        updateShift();
        updateStrip();
    }

    private void pickPrediction(String word) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (word.equals("?") || word.equals("!")) {
            // punctuation sits right after the word: take back the space first
            ic.beginBatchEdit();
            CharSequence b = ic.getTextBeforeCursor(1, 0);
            if (b != null && b.length() == 1 && b.charAt(0) == ' ') ic.deleteSurroundingText(1, 0);
            ic.commitText(word + " ", 1);
            ic.endBatchEdit();
            prevWord = null; prevWord2 = null;
            lastEditTime = lastSpaceTime = SystemClock.uptimeMillis();
            autoSpaced = true;
            updateShift();
            updateStrip();
            return;
        }
        ic.commitText(word + " ", 1);
        if (!noLearn) dict.learn(word, prevWord, prevWord2);
        gainXp(word, false);
        prevWord2 = prevWord;
        prevWord = word;
        lastEditTime = lastSpaceTime = SystemClock.uptimeMillis();
        autoSpaced = true;
        updateShift();
        updateStrip();
    }

    // ================================================================= panels

    private void buildPanels() {
        // --- Emoji
        emojiPanel = new LinearLayout(this);
        emojiPanel.setOrientation(LinearLayout.VERTICAL);
        emojiScroll = new ScrollView(this);
        emojiScroll.setVerticalScrollBarEnabled(false);
        emojiGrid = new EmojiGrid(this, gp);
        emojiGrid.feedback = () -> feedback(false);
        emojiGrid.setOnPick(e -> {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) ic.commitText(e, 1);
            if (emojiTab != Emojis.KAOMOJI_TAB) prefs.pushRecentEmoji(e);
            stats.emoji(e);
        });
        // hold an emoji to pick a skin tone; it becomes the default for all people/hand emoji
        emojiGrid.setOnTone(t -> {
            if (t == prefs.integer("skintone", 0)) return;
            prefs.setInt("skintone", t);
            handler.postDelayed(() -> { if (emojiTab != 0) showEmojiTab(emojiTab); }, 50);
        });
        emojiScroll.addView(emojiGrid);
        emojiPanel.addView(emojiScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        emojiTabs = new PadView(this, gp);
        emojiTabs.setEmojiLabels(true);
        emojiTabs.setTextScale(0.5f);
        emojiTabs.feedback = () -> feedback(false);
        List<List<PadView.Btn>> tabRows = new ArrayList<>();
        List<PadView.Btn> tabs = new ArrayList<>();
        tabs.add(new PadView.Btn("abc", null, GlassPainter.IC_KEYBOARD).weight(1.3f));
        tabs.add(new PadView.Btn("find", null, GlassPainter.IC_SEARCH).weight(1.1f));
        for (int i = 0; i < Emojis.TABS.length; i++) tabs.add(new PadView.Btn("t" + i, Emojis.TABS[i], 0));
        tabs.add(new PadView.Btn("del", null, GlassPainter.IC_DEL).weight(1.3f).repeating());
        tabRows.add(tabs);
        emojiTabs.setRows(tabRows);
        emojiTabs.setOnPress(b -> {
            if (b.id.equals("abc")) showPanel(P_NONE);
            else if (b.id.equals("find")) startEmojiSearch();
            else if (b.id.equals("del")) handleDelete(getCurrentInputConnection());
            else showEmojiTab(Integer.parseInt(b.id.substring(1)));
        });
        emojiPanel.addView(emojiTabs, new LinearLayout.LayoutParams(-1, (int) (44 * dp)));

        // --- Clipboard
        clipScroll = new ScrollView(this);
        clipScroll.setVerticalScrollBarEnabled(false);
        clipList = new CardList(this, gp);
        clipList.feedback = () -> feedback(false);
        clipScroll.addView(clipList);
        clipList.setOnCard(new CardList.OnCard() {
            @Override public void tap(CardList.Card c) {
                if (panel == P_STATS) return;
                if (panel == P_ORDERS) {   // insert this order's details
                    if (!(c.tag instanceof Long)) return;
                    for (Prefs.Order o : prefs.orders()) if (o.id == (Long) c.tag) {
                        InputConnection ic = getCurrentInputConnection();
                        if (ic != null) { commitComposing(); ic.commitText("Your order: " + o.items + "\nTotal: " + Business.rupees(o.total) + (o.paid ? "\nPayment received, thank you!" : ""), 1); }
                    }
                    return;
                }
                if (panel == P_PRICE) {
                    if (c.tag instanceof Integer) priceAdd((Integer) c.tag, 1);
                    return;
                }
                if (panel == P_DETECT) {
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null && c.tag instanceof Business.Found) { commitComposing(); ic.commitText(((Business.Found) c.tag).value, 1); }
                    return;
                }
                if (panel == P_CLIP && c.tag instanceof Integer) {
                    List<Prefs.Clip> cl = prefs.clips();
                    int ix = (Integer) c.tag;
                    if (ix < cl.size() && cl.get(ix).img != null) { sendClipImage(cl.get(ix).img); return; }
                }
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) { commitComposing(); ic.commitText(c.body, 1); }
            }
            @Override public void icon(CardList.Card c, int i) {
                if (panel == P_DETECT && c.tag instanceof Business.Found) { detectedAction((Business.Found) c.tag, c.icons[i]); return; }
                if (panel == P_ORDERS && c.tag instanceof Long) {
                    List<Prefs.Order> os = prefs.orders();
                    for (int k = 0; k < os.size(); k++) if (os.get(k).id == (Long) c.tag) {
                        Prefs.Order o = os.get(k);
                        int ic = c.icons[i];
                        if (ic == GlassPainter.IC_RUPEE) { o.paid = !o.paid; toast(o.paid ? "Marked paid" : "Marked unpaid"); }
                        else if (ic == GlassPainter.IC_CHECK) { o.delivered = !o.delivered; toast(o.delivered ? "Marked delivered" : "Marked not delivered"); }
                        else if (ic == GlassPainter.IC_TRASH) { os.remove(k); toast("Order removed"); }
                        break;
                    }
                    prefs.saveOrders(os);
                    feedback(false);
                    refreshOrders();
                    updateStrip();
                    return;
                }
                if (panel == P_PRICE) {
                    if (!(c.tag instanceof Integer)) return;
                    int idx = (Integer) c.tag;
                    if (c.icons[i] == GlassPainter.IC_PLUS) priceAdd(idx, 1);
                    else if (c.icons[i] == GlassPainter.IC_CLOSE) priceAdd(idx, -1);
                    else {   // send just this item's price
                        List<Prefs.Product> ps = prefs.products();
                        InputConnection ic = getCurrentInputConnection();
                        if (ic != null && idx < ps.size()) {
                            Prefs.Product p = ps.get(idx);
                            commitComposing();
                            ic.commitText(p.name + " — " + Business.rupees(p.price) + (p.unit.isEmpty() ? "" : " / " + p.unit), 1);
                        }
                    }
                    return;
                }
                if (panel == P_STATS || c.tag == null) return;
                List<Prefs.Clip> clips = prefs.clips();
                int idx = (Integer) c.tag;
                if (idx >= clips.size()) return;
                int icon = c.icons[i];
                if (icon == GlassPainter.IC_PIN || icon == GlassPainter.IC_PIN_ON) clips.get(idx).pinned = !clips.get(idx).pinned;
                else if (icon == GlassPainter.IC_SNIPPET) {
                    List<Prefs.Snippet> sn = prefs.snippets();
                    String body = clips.get(idx).text;
                    String title = body.length() > 24 ? body.substring(0, 24) + "…" : body;
                    sn.add(0, new Prefs.Snippet(title.replace('\n', ' '), body, ""));
                    prefs.saveSnippets(sn);
                    toast("Saved to Quick text");
                } else {
                    Prefs.Clip gone = clips.remove(idx);
                    if (gone.img != null) {
                        new java.io.File(new java.io.File(getFilesDir(), "clipimg"), gone.img).delete();
                        clipThumbs.remove(gone.img);
                    }
                }
                prefs.saveClips(clips);
                refreshClips();
            }
        });

        // --- Snippets
        snipScroll = new ScrollView(this);
        snipScroll.setVerticalScrollBarEnabled(false);
        snipList = new CardList(this, gp);
        snipList.feedback = () -> feedback(false);
        snipScroll.addView(snipList);
        snipList.setOnCard(new CardList.OnCard() {
            @Override public void tap(CardList.Card c) {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) { commitComposing(); ic.commitText(c.body, 1); }
            }
            @Override public void icon(CardList.Card c, int i) { }
        });

        // --- Calculator
        calcPanel = new LinearLayout(this);
        calcPanel.setOrientation(LinearLayout.VERTICAL);
        CalcDisplay cd = new CalcDisplay(this, gp);
        cd.feedback = () -> feedback(false);
        cd.setModel(new CalcDisplay.Model() {
            @Override public String expr() { return calcExpr; }
            @Override public int cursor() { return Math.min(calcCursor, calcExpr.length()); }
            @Override public void setCursor(int c) { calcCursor = c; calcJustEvaluated = false; updateStrip(); }
            @Override public String history() { return calcHistory; }
            @Override public boolean evaluated() { return calcJustEvaluated; }
        });
        calcDisplay = cd;
        calcDisplay.setWillNotDraw(false);
        calcPanel.addView(calcDisplay, new LinearLayout.LayoutParams(-1, 0, 2.1f));
        calcPad = new PadView(this, gp);
        calcPad.feedback = () -> feedback(false);
        calcPad.setGaps(7, 6);
        calcPad.setRows(calcRows());
        calcPad.setOnPress(this::calcPress);
        calcPanel.addView(calcPad, new LinearLayout.LayoutParams(-1, 0, 5f));

        // --- Text editing
        editPad = new PadView(this, gp);
        editPad.feedback = () -> feedback(false);
        editPad.setRows(editRows());
        editPad.setOnPress(this::editPress);

        // --- Business
        bizPad = new PadView(this, gp);
        bizPad.feedback = () -> feedback(false);
        bizPad.setGaps(8, 8);
        {
            List<List<PadView.Btn>> r = new ArrayList<>();
            r.add(row(new PadView.Btn("req", "Request payment", GlassPainter.IC_RUPEE).style(GlassPainter.STYLE_ACTION),
                    new PadView.Btn("qr", "Payment QR", GlassPainter.IC_QR)));
            r.add(row(new PadView.Btn("prices", "Price list & order", GlassPainter.IC_GRID),
                    new PadView.Btn("upi", "Send UPI ID", GlassPainter.IC_SEND)));
            r.add(row(new PadView.Btn("hours", "Shop hours & location", GlassPainter.IC_CLOCK),
                    new PadView.Btn("orders", "Orders", GlassPainter.IC_CHECK)));
            bizPad.setRows(r);
        }
        bizPad.setOnPress(b -> {
            InputConnection ic = getCurrentInputConnection();
            switch (b.id) {
                case "req":
                    if (!bizReady()) return;
                    calcExpr = ""; calcCursor = 0; calcHistory = "Amount to request"; calcJustEvaluated = false;
                    showPanel(P_CALC);
                    toast("Type the amount, then tap ₹ Request");
                    break;
                case "qr": if (bizReady()) sendPaymentQr(0); break;
                case "hours": if (ic != null) { commitComposing(); ic.commitText(Business.hoursText(prefs, java.util.Calendar.getInstance()), 1); } break;
                case "upi": if (bizReady() && ic != null) { commitComposing(); ic.commitText(Business.paymentText(prefs, 0), 1); } break;
                case "setup": openSettings("business"); break;
                case "prices": showPanel(P_PRICE); break;
                case "orders": showPanel(P_ORDERS); break;
                case "kb": showPanel(P_NONE); break;
            }
        });

        mediaScroll = new ScrollView(this);
        mediaScroll.setVerticalScrollBarEnabled(false);
        mediaGrid = new MediaGrid(this, gp);
        mediaGrid.feedback = () -> feedback(false);
        mediaGrid.setOnPick(this::sendMedia);
        mediaScroll.addView(mediaGrid);
        for (View v : new View[]{emojiPanel, clipScroll, snipScroll, calcPanel, editPad, bizPad, mediaScroll}) {
            v.setVisibility(View.GONE);
            content.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }
    }

    private void showEmojiTab(int i) {
        emojiTab = i;
        List<String> list = Emojis.tab(i, prefs);
        emojiGrid.setItems(list, i == 0 ? "Emoji you use will show up here" : "");
        emojiScroll.scrollTo(0, 0);
        for (PadView.Btn b : emojiTabs.rows().get(0)) b.selected = b.id.equals("t" + i);
        emojiTabs.invalidate();
    }

    private void priceAdd(int idx, int delta) {
        int q = (cart.containsKey(idx) ? cart.get(idx) : 0) + delta;
        if (q <= 0) cart.remove(idx); else cart.put(idx, q);
        orderSent = -1;
        feedback(false);
        refreshPrices();
        updateStrip();
    }

    private void refreshOrders() {
        List<CardList.Card> cards = new ArrayList<>();
        for (Prefs.Order o : prefs.orders()) {
            CardList.Card c = new CardList.Card();
            c.title = Business.when(o.time) + (o.note != null && !o.note.isEmpty() ? "  ·  " + o.note : o.app != null && !o.app.isEmpty() ? "  ·  " + o.app : "");
            c.body = o.items + "\n" + Business.rupees(o.total) + "   ·   " + (o.paid ? "Paid ✓" : "Unpaid") + "   ·   " + (o.delivered ? "Delivered ✓" : "To deliver");
            c.badge = o.paid && o.delivered ? "done" : null;
            c.icons = new int[]{GlassPainter.IC_RUPEE, GlassPainter.IC_CHECK, GlassPainter.IC_TRASH};
            c.tag = o.id;
            cards.add(c);
        }
        clipList.setCards(cards, "Orders you send from Price list & order are saved here. Tap ₹ for paid, ✓ for delivered.");
    }

    /** Friendly name of the app you're typing in (for the order record). */
    private String currentAppLabel() {
        try {
            EditorInfo ei = getCurrentInputEditorInfo();
            if (ei == null || ei.packageName == null) return "";
            android.content.pm.PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(ei.packageName, 0)).toString();
        } catch (Exception e) { return ""; }
    }

    private void refreshPrices() {
        List<Prefs.Product> ps = prefs.products();
        cart.keySet().removeIf(k -> k >= ps.size());
        List<CardList.Card> cards = new ArrayList<>();
        for (int i = 0; i < ps.size(); i++) {
            Prefs.Product p = ps.get(i);
            int q = cart.containsKey(i) ? cart.get(i) : 0;
            CardList.Card c = new CardList.Card();
            c.title = p.name;
            c.body = Business.rupees(p.price) + (p.unit.isEmpty() ? "" : " / " + p.unit)
                    + (q > 0 ? "   ·   in order × " + q + " = " + Business.rupees(p.price * q) : "");
            c.badge = q > 0 ? "× " + q : null;
            c.icons = q > 0 ? new int[]{GlassPainter.IC_SEND, GlassPainter.IC_CLOSE, GlassPainter.IC_PLUS}
                    : new int[]{GlassPainter.IC_SEND, GlassPainter.IC_PLUS};
            c.tag = i;
            cards.add(c);
        }
        clipList.setCards(cards, "Add your products and prices in Glass Keys settings → Price list");
    }

    private void refreshClips() {
        List<Prefs.Clip> clips = prefs.clips();
        // pinned first
        List<CardList.Card> cards = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < clips.size(); i++) {
            Prefs.Clip c = clips.get(i);
            if (c.pinned != (pass == 0)) continue;
            CardList.Card card = new CardList.Card();
            card.tag = i;
            if (c.img != null) {
                card.image = clipThumb(c.img);
                if (card.image == null) continue;
                card.body = "Copied image\nTap to send";
                card.icons = new int[]{c.pinned ? GlassPainter.IC_PIN_ON : GlassPainter.IC_PIN, GlassPainter.IC_TRASH};
                cards.add(card);
                continue;
            }
            card.body = c.text;
            card.icons = new int[]{c.pinned ? GlassPainter.IC_PIN_ON : GlassPainter.IC_PIN, GlassPainter.IC_SNIPPET, GlassPainter.IC_TRASH};
            cards.add(card);
        }
        clipList.setCards(cards, "Copy something and it will appear here");
    }

    private void refreshSnippets() {
        List<CardList.Card> cards = new ArrayList<>();
        for (Prefs.Snippet s : prefs.snippets()) {
            CardList.Card card = new CardList.Card();
            card.title = s.title;
            card.body = s.text;
            card.badge = s.shortcut;
            cards.add(card);
        }
        snipList.setCards(cards, "No quick text yet — add some in settings");
    }

    private void showPanel(int p) {
        if (content == null) return;
        if (p != P_NONE) commitComposing();
        panel = p;
        keyboard.setVisibility(p == P_NONE ? View.VISIBLE : View.GONE);
        emojiPanel.setVisibility(p == P_EMOJI ? View.VISIBLE : View.GONE);
        if (p != P_NONE) emojiSearch = false;
        clipScroll.setVisibility(p == P_CLIP || p == P_STATS || p == P_DETECT || p == P_PRICE || p == P_ORDERS ? View.VISIBLE : View.GONE);
        snipScroll.setVisibility(p == P_SNIP ? View.VISIBLE : View.GONE);
        calcPanel.setVisibility(p == P_CALC ? View.VISIBLE : View.GONE);
        editPad.setVisibility(p == P_EDIT ? View.VISIBLE : View.GONE);
        bizPad.setVisibility(p == P_BIZ ? View.VISIBLE : View.GONE);
        mediaScroll.setVisibility(p == P_MEDIA ? View.VISIBLE : View.GONE);
        if (p == P_MEDIA) { mediaGrid.setItems(Media.all(this)); mediaScroll.scrollTo(0, 0); }
        if (p == P_EMOJI) showEmojiTab(prefs.recentEmoji().isEmpty() ? 1 : 0);
        if (p == P_CLIP) { refreshClips(); clipScroll.scrollTo(0, 0); }
        if (p == P_STATS) { refreshStats(); clipScroll.scrollTo(0, 0); }
        if (p == P_DETECT) { refreshDetected(); clipScroll.scrollTo(0, 0); }
        if (p == P_PRICE) { refreshPrices(); clipScroll.scrollTo(0, 0); }
        if (p == P_ORDERS) { refreshOrders(); clipScroll.scrollTo(0, 0); }
        if (p == P_SNIP) { refreshSnippets(); snipScroll.scrollTo(0, 0); }
        if (p == P_CALC) calcDisplay.invalidate();
        if (p == P_EDIT) { selectMode = false; editPad.setRows(editRows()); }
        if (p == P_NONE) updateShift();
        View shown = p == P_NONE ? keyboard : p == P_EMOJI ? emojiPanel : (p == P_CLIP || p == P_STATS || p == P_DETECT || p == P_PRICE || p == P_ORDERS) ? clipScroll
                : p == P_SNIP ? snipScroll : p == P_CALC ? calcPanel : p == P_BIZ ? bizPad : p == P_MEDIA ? mediaScroll : editPad;
        shown.animate().cancel();
        shown.setAlpha(1f); shown.setTranslationY(0f); shown.setScaleX(1f); shown.setScaleY(1f);
        // returning to the keys happens constantly: no animation, you can type at once
        if (p != P_NONE && prefs.glassRipple()) {
            shown.setAlpha(0f);
            if (!reducedMotion) {
                shown.setTranslationY(8 * dp);
                shown.setScaleX(0.98f);
                shown.setScaleY(0.98f);
            }
            shown.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(reducedMotion ? 150 : 200).setInterpolator(Motion.EASE_OUT).start();
        }
        overlay.invalidate();
        updateStrip();
    }

    private void panelHeader(List<StripView.Cell> cells) {
        cells.add(StripView.Cell.icon(GlassPainter.IC_KEYBOARD, () -> showPanel(P_NONE)));
        switch (panel) {
            case P_EMOJI:
                cells.add(StripView.Cell.title("Emoji"));
                break;
            case P_STATS:
                cells.add(StripView.Cell.title(prefs.pack() == 1 ? "Your typing level" : "Your typing"));
                break;
            case P_MEDIA:
                cells.add(StripView.Cell.title("My stickers & GIFs"));
                cells.add(StripView.Cell.icon(GlassPainter.IC_PLUS, () -> openSettings("stickers")));
                break;
            case P_BIZ:
                cells.add(StripView.Cell.title(Business.name(prefs).isEmpty() ? "Business tools" : Business.name(prefs)));
                cells.add(StripView.Cell.icon(GlassPainter.IC_GEAR, () -> openSettings("business")));
                break;
            case P_ORDERS: {
                List<Prefs.Order> os = prefs.orders();
                int today = 0; double due = 0;
                for (Prefs.Order o : os) if (Business.sameDay(o.time, System.currentTimeMillis())) { today++; if (!o.paid) due += o.total; }
                cells.add(StripView.Cell.title("Today: " + today + (today == 1 ? " order" : " orders") + (due > 0 ? " · due " + Business.rupees(due) : "")));
                StripView.Cell sm = StripView.Cell.chip(GlassPainter.IC_SEND, "Day summary", () -> {
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null) { commitComposing(); ic.commitText(Business.daySummary(prefs.orders()), 1); }
                });
                cells.add(sm);
                break;
            }
            case P_DETECT:
                cells.add(StripView.Cell.title("Found in what you copied · tap to insert"));
                break;
            case P_PRICE: {
                List<Prefs.Product> ps = prefs.products();
                if (ps.isEmpty()) {
                    cells.add(StripView.Cell.title("Price list"));
                    cells.add(StripView.Cell.icon(GlassPainter.IC_PLUS, () -> openSettings("prices")));
                    break;
                }
                int items = 0;
                for (int q : cart.values()) items += q;
                if (items == 0) {
                    cells.add(StripView.Cell.chip(GlassPainter.IC_SEND, "Send price list", () -> {
                        InputConnection ic = getCurrentInputConnection();
                        if (ic != null) { commitComposing(); ic.commitText(Business.priceListText(prefs, prefs.products()), 1); }
                    }));
                    cells.add(StripView.Cell.title("Tap items to build an order"));
                } else {
                    final double total = Business.orderTotal(ps, cart);
                    if (orderSent == total && !Business.upi(prefs).isEmpty()) {
                        StripView.Cell rq = StripView.Cell.chip(GlassPainter.IC_RUPEE, "Request " + Business.rupees(total), () -> requestPayment(total));
                        rq.active = true;
                        cells.add(rq);
                    } else {
                        StripView.Cell oc = StripView.Cell.chip(GlassPainter.IC_SEND, "Send order · " + Business.rupees(total), () -> {
                            InputConnection ic = getCurrentInputConnection();
                            if (ic == null) return;
                            commitComposing();
                            ic.commitText(Business.orderText(prefs, prefs.products(), cart), 1);
                            orderSent = total;
                            // keep a record in the order tracker
                            prefs.addOrder(Business.cartSummary(prefs.products(), cart), total, currentAppLabel());
                            toast("Order sent and saved to Orders");
                            updateStrip();
                        });
                        oc.active = true;
                        cells.add(oc);
                    }
                    cells.add(StripView.Cell.title(items + (items == 1 ? " item" : " items")));
                    cells.add(StripView.Cell.icon(GlassPainter.IC_TRASH, () -> { cart.clear(); orderSent = -1; refreshPrices(); updateStrip(); }));
                }
                cells.add(StripView.Cell.icon(GlassPainter.IC_GEAR, () -> openSettings("prices")));
                break;
            }
            case P_CLIP:
                cells.add(StripView.Cell.title("Clipboard · pinned items never expire"));
                cells.add(StripView.Cell.icon(GlassPainter.IC_TRASH, () -> {
                    List<Prefs.Clip> keep = new ArrayList<>();
                    for (Prefs.Clip c : prefs.clips()) if (c.pinned) keep.add(c);
                    prefs.saveClips(keep);
                    refreshClips();
                    toast("Cleared (pinned kept)");
                }));
                break;
            case P_SNIP:
                cells.add(StripView.Cell.title("Quick text · type shortcut + space"));
                cells.add(StripView.Cell.icon(GlassPainter.IC_PLUS, () -> openSettings("snippets")));
                break;
            case P_CALC: {
                int rate = prefs.gstRate();
                StripView.Cell g1 = StripView.Cell.chip(0, "+GST " + rate + "%", () -> calcGst(true));
                g1.longAction = () -> {
                    int[] rates = {5, 12, 18, 28};
                    int cur = prefs.gstRate(), next = 18;
                    for (int i = 0; i < rates.length; i++) if (rates[i] == cur) next = rates[(i + 1) % rates.length];
                    prefs.setInt("gst", next);
                    toast("GST rate " + next + "%");
                    updateStrip();
                };
                cells.add(g1);
                cells.add(StripView.Cell.chip(0, "−GST", () -> calcGst(false)));
                Double pv = Calc.eval(calcExpr);
                if (pv != null && pv > 0) {
                    final double amt = Math.round(pv * 100) / 100.0;
                    if (requestedAmount == amt) {
                        cells.add(StripView.Cell.chip(GlassPainter.IC_QR, "Send QR", () -> sendPaymentQr(amt)));
                    } else {
                        cells.add(StripView.Cell.chip(GlassPainter.IC_RUPEE, "Request", () -> requestPayment(amt)));
                    }
                }
                Double v = Calc.eval(calcExpr);
                if (v != null) {
                    final String res = Calc.format(v, false);
                    StripView.Cell ins = StripView.Cell.chip(GlassPainter.IC_CHECK, "Insert", () -> {
                        InputConnection ic = getCurrentInputConnection();
                        if (ic != null) ic.commitText(res, 1);
                    });
                    ins.active = true;
                    ins.longAction = () -> {
                        InputConnection ic = getCurrentInputConnection();
                        if (ic != null) ic.commitText(prettyExpr(calcExpr) + " = " + Calc.format(v, true), 1);
                        toast("Inserted the full sum");
                    };
                    cells.add(ins);
                }
                break;
            }
            case P_EDIT:
                cells.add(StripView.Cell.title(countText()));
                break;
        }
    }

    private String countText() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "Text editing";
        ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
        if (et == null || et.text == null) return "Text editing";
        String t = et.text.toString();
        String trimmed = t.trim();
        int words = trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
        return words + " words · " + t.length() + " characters";
    }

    // ---------------- calculator

    private String calcHistory = "";
    private boolean calcJustEvaluated;

    private List<List<PadView.Btn>> calcRows() {
        int F = GlassPainter.STYLE_FUNC, O = GlassPainter.STYLE_ACTIVE, A = GlassPainter.STYLE_ACTION, K = GlassPainter.STYLE_KEY;
        List<List<PadView.Btn>> r = new ArrayList<>();
        r.add(row(b("C", "AC", F), b("()", "( )", F), b("%", "%", F), b("÷", "÷", O).big()));
        r.add(row(b("7", "7", K).big(), b("8", "8", K).big(), b("9", "9", K).big(), b("×", "×", O).big()));
        r.add(row(b("4", "4", K).big(), b("5", "5", K).big(), b("6", "6", K).big(), b("−", "−", O).big()));
        r.add(row(b("1", "1", K).big(), b("2", "2", K).big(), b("3", "3", K).big(), b("+", "+", O).big()));
        r.add(row(b("0", "0", K).big(), b(".", ".", K).big(), new PadView.Btn("bk", null, GlassPainter.IC_DEL).style(F).repeating(), b("=", "=", A).big()));
        return r;
    }

    /** Pretty display: Indian digit grouping and proper operator signs. */
    private static String prettyExpr(String e) {
        StringBuilder out = new StringBuilder();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[0-9]+(\\.[0-9]*)?").matcher(e);
        int last = 0;
        while (m.find()) {
            out.append(e, last, m.start());
            String num = m.group();
            int dot = num.indexOf('.');
            String ip = dot >= 0 ? num.substring(0, dot) : num;
            String fp = dot >= 0 ? num.substring(dot) : "";
            try { out.append(Calc.format(Double.parseDouble(ip), true)).append(fp); } catch (Exception x) { out.append(num); }
            last = m.end();
        }
        out.append(e.substring(last));
        return out.toString().replace("*", "×").replace("/", "÷").replace("-", "−")
                .replace("+", " + ").replace("−", " − ").replace("×", " × ").replace("÷", " ÷ ").replace("  ", " ").trim();
    }

    private static boolean isOp(char c) { return "+−×÷".indexOf(c) >= 0; }

    private void calcGst(boolean add) {
        Double v = Calc.eval(calcExpr);
        if (v == null) { toast("Type an amount first"); return; }
        double g = prefs.gstRate() / 100.0;
        double res = add ? v * (1 + g) : v / (1 + g);
        double tax = Math.abs(res - v);
        res = Math.round(res * 100) / 100.0;
        calcHistory = Calc.format(v, true) + (add ? " + " : " − ") + "GST " + prefs.gstRate() + "% (" + Calc.format(Math.round(tax * 100) / 100.0, true) + ")";
        calcExpr = Calc.format(res, false);
        calcCursor = calcExpr.length();
        calcJustEvaluated = true;
        feedback(false);
        calcDisplay.invalidate();
        updateStrip();
    }

    private int calcCursor = 0;

    /** Every key edits at the cursor, so you can fix the middle of a long sum. */
    private void calcPress(PadView.Btn b) {
        String e = calcExpr;
        int cur = Math.max(0, Math.min(e.length(), calcCursor));
        String before = e.substring(0, cur), after = e.substring(cur);
        char lastCh = before.isEmpty() ? 0 : before.charAt(before.length() - 1);
        boolean atEnd = after.isEmpty();
        switch (b.id) {
            case "C": calcExpr = ""; calcHistory = ""; calcJustEvaluated = false; calcCursor = 0; break;
            case "bk":
                if (calcJustEvaluated && atEnd) { calcExpr = ""; calcCursor = 0; calcJustEvaluated = false; }
                else if (!before.isEmpty()) {
                    // delete an operator with its neighbouring char logic kept simple: one char
                    before = before.substring(0, before.length() - 1);
                    calcExpr = before + after; calcCursor = before.length();
                }
                break;
            case "=": {
                Double v = Calc.eval(e);
                if (v != null && !calcJustEvaluated) {
                    calcHistory = prettyExpr(e) + " =";
                    calcExpr = Calc.format(v, false);
                    calcCursor = calcExpr.length();
                    calcJustEvaluated = true;
                }
                break;
            }
            case "()": {
                if (calcJustEvaluated && atEnd) { before = ""; after = ""; lastCh = 0; calcJustEvaluated = false; }
                int open = 0;
                for (char ch : before.toCharArray()) { if (ch == '(') open++; else if (ch == ')') open--; }
                boolean close = open > 0 && (Character.isDigit(lastCh) || lastCh == ')' || lastCh == '%');
                String ins = close ? ")" : ((Character.isDigit(lastCh) || lastCh == ')') ? "×(" : "(");
                before += ins;
                calcExpr = before + after; calcCursor = before.length();
                break;
            }
            case "+": case "−": case "×": case "÷":
                calcJustEvaluated = false;
                if (before.isEmpty()) {
                    if (b.id.equals("−")) { before = "−"; calcExpr = before + after; calcCursor = 1; }
                    break;
                }
                if (isOp(lastCh)) before = before.substring(0, before.length() - 1) + b.id;
                else if (lastCh != '(') before = before + b.id;
                // avoid two operators in a row when inserting in the middle
                if (!after.isEmpty() && isOp(after.charAt(0)) && isOp(before.charAt(before.length() - 1))) after = after.substring(1);
                calcExpr = before + after; calcCursor = before.length();
                break;
            case "%":
                calcJustEvaluated = false;
                if (Character.isDigit(lastCh) || lastCh == ')') { before += "%"; calcExpr = before + after; calcCursor = before.length(); }
                break;
            case ".": {
                if (calcJustEvaluated && atEnd) { before = ""; after = ""; calcJustEvaluated = false; }
                // is there already a point in the number around the cursor?
                int l = before.length() - 1;
                while (l >= 0 && Character.isDigit(before.charAt(l))) l--;
                boolean hasPoint = l >= 0 && before.charAt(l) == '.';
                int r = 0;
                while (r < after.length() && Character.isDigit(after.charAt(r))) r++;
                if (r < after.length() && after.charAt(r) == '.') hasPoint = true;
                if (hasPoint) break;
                before += (before.isEmpty() || !Character.isDigit(before.charAt(before.length() - 1))) ? "0." : ".";
                calcExpr = before + after; calcCursor = before.length();
                break;
            }
            default: // digits
                if (calcJustEvaluated && atEnd) { before = ""; after = ""; calcJustEvaluated = false; }
                if (before.endsWith(")") || before.endsWith("%")) before += "×";
                before += b.label;
                calcExpr = before + after; calcCursor = before.length();
        }
        requestedAmount = -1;
        ((CalcDisplay) calcDisplay).poke();
        updateStrip();
    }

    private static PadView.Btn b(String id, String label, int style) { return new PadView.Btn(id, label, 0).style(style); }

    private static List<PadView.Btn> row(PadView.Btn... bs) {
        List<PadView.Btn> l = new ArrayList<>();
        for (PadView.Btn x : bs) l.add(x);
        return l;
    }

    // ---------------- text editing

    private List<List<PadView.Btn>> editRows() {
        int F = GlassPainter.STYLE_FUNC, K = GlassPainter.STYLE_KEY;
        List<List<PadView.Btn>> r = new ArrayList<>();
        PadView.Btn sel = new PadView.Btn("sel", "Select", GlassPainter.IC_SELECT);
        sel.selected = selectMode;
        r.add(row(new PadView.Btn("home", "Line start", GlassPainter.IC_LEFT).style(F),
                new PadView.Btn("up", null, GlassPainter.IC_UP).style(K).repeating(),
                new PadView.Btn("end", "Line end", GlassPainter.IC_RIGHT).style(F),
                new PadView.Btn("undo", "Undo", GlassPainter.IC_UNDO).style(F),
                new PadView.Btn("redo", "Redo", GlassPainter.IC_REDO).style(F)));
        r.add(row(new PadView.Btn("left", null, GlassPainter.IC_LEFT).style(K).repeating(), sel,
                new PadView.Btn("right", null, GlassPainter.IC_RIGHT).style(K).repeating(),
                new PadView.Btn("copy", "Copy", GlassPainter.IC_COPY).style(F),
                new PadView.Btn("cut", "Cut", GlassPainter.IC_CUT).style(F)));
        r.add(row(new PadView.Btn("all", "All", GlassPainter.IC_SELECT).style(F),
                new PadView.Btn("down", null, GlassPainter.IC_DOWN).style(K).repeating(),
                new PadView.Btn("del", "Delete", GlassPainter.IC_DEL).style(F).repeating(),
                new PadView.Btn("paste", "Paste", GlassPainter.IC_PASTE).style(F),
                new PadView.Btn("clip", "History", GlassPainter.IC_CLIP).style(F)));
        r.add(row(b("UP", "ABC", F), b("low", "abc", F), b("title", "Abc", F), b("sent", "Abc.", F),
                new PadView.Btn("kb", "Done", GlassPainter.IC_KEYBOARD).style(GlassPainter.STYLE_ACTION)));
        return r;
    }

    private void sendKey(int code, int meta) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        long t = SystemClock.uptimeMillis();
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta));
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta));
    }

    private void editPress(PadView.Btn b) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        int shiftMeta = selectMode ? KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON : 0;
        switch (b.id) {
            case "left": sendKey(KeyEvent.KEYCODE_DPAD_LEFT, shiftMeta); break;
            case "right": sendKey(KeyEvent.KEYCODE_DPAD_RIGHT, shiftMeta); break;
            case "up": sendKey(KeyEvent.KEYCODE_DPAD_UP, shiftMeta); break;
            case "down": sendKey(KeyEvent.KEYCODE_DPAD_DOWN, shiftMeta); break;
            case "home": sendKey(KeyEvent.KEYCODE_MOVE_HOME, shiftMeta); break;
            case "end": sendKey(KeyEvent.KEYCODE_MOVE_END, shiftMeta); break;
            case "sel": selectMode = !selectMode; editPad.setRows(editRows()); break;
            case "all": ic.performContextMenuAction(android.R.id.selectAll); break;
            case "copy": ic.performContextMenuAction(android.R.id.copy); break;
            case "cut": ic.performContextMenuAction(android.R.id.cut); break;
            case "paste": ic.performContextMenuAction(android.R.id.paste); break;
            case "undo": sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON); break;
            case "redo": sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON | KeyEvent.META_SHIFT_ON); break;
            case "del": handleDelete(ic); break;
            case "clip": showPanel(P_CLIP); return;
            case "kb": showPanel(P_NONE); return;
            case "UP": case "low": case "title": case "sent": convertCase(ic, b.id); break;
        }
        updateStrip();
    }

    private void convertCase(InputConnection ic, String mode) {
        CharSequence sel = ic.getSelectedText(0);
        String src;
        boolean fromSelection = sel != null && sel.length() > 0;
        if (fromSelection) src = sel.toString();
        else {
            CharSequence before = ic.getTextBeforeCursor(200, 0);
            if (before == null || before.length() == 0) { toast("Select some text first"); return; }
            String t = before.toString();
            int i = t.length();
            while (i > 0 && Character.isWhitespace(t.charAt(i - 1))) i--;
            int end = i;
            while (i > 0 && !Character.isWhitespace(t.charAt(i - 1))) i--;
            if (end == i) return;
            src = t.substring(i, end);
            ic.deleteSurroundingText(t.length() - i, 0);
            src = src + t.substring(end);
        }
        String out;
        switch (mode) {
            case "UP": out = src.toUpperCase(); break;
            case "low": out = src.toLowerCase(); break;
            case "title": {
                StringBuilder sb = new StringBuilder();
                boolean start = true;
                for (char ch : src.toLowerCase().toCharArray()) {
                    sb.append(start ? Character.toUpperCase(ch) : ch);
                    start = Character.isWhitespace(ch);
                }
                out = sb.toString();
                break;
            }
            default: {
                StringBuilder sb = new StringBuilder();
                boolean start = true;
                for (char ch : src.toLowerCase().toCharArray()) {
                    if (start && Character.isLetter(ch)) { sb.append(Character.toUpperCase(ch)); start = false; }
                    else sb.append(ch);
                    if (ch == '.' || ch == '!' || ch == '?') start = true;
                }
                out = sb.toString();
            }
        }
        ic.commitText(out, 1);
        if (fromSelection) {
            // keep it selected so you can try another case
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et != null) {
                int end = et.selectionStart + et.startOffset;
                ic.setSelection(end - out.length(), end);
            }
        }
    }

    // ================================================================= autofill (Android 11+)

    @Override
    public android.view.inputmethod.InlineSuggestionsRequest onCreateInlineSuggestionsRequest(Bundle uiExtras) {
        if (Build.VERSION.SDK_INT < 30 || !prefs.bool("autofill", true)) return null;
        // AndroidX "v1" inline UI style, built by hand (no AndroidX in this app)
        Bundle v1 = new Bundle();
        v1.putBoolean("style_v1", true);
        Bundle style = new Bundle();
        style.putBundle("androidx.autofill.inline.ui.version:v1", v1);
        ArrayList<String> versions = new ArrayList<>();
        versions.add("androidx.autofill.inline.ui.version:v1");
        style.putStringArrayList("androidx.autofill.inline.ui.version:key", versions);
        int w = getResources().getDisplayMetrics().widthPixels;
        android.widget.inline.InlinePresentationSpec spec = new android.widget.inline.InlinePresentationSpec.Builder(
                new android.util.Size((int) (56 * dp), (int) (36 * dp)),
                new android.util.Size(w, (int) (40 * dp))).setStyle(style).build();
        List<android.widget.inline.InlinePresentationSpec> specs = new ArrayList<>();
        specs.add(spec);
        return new android.view.inputmethod.InlineSuggestionsRequest.Builder(specs)
                .setMaxSuggestionCount(6).build();
    }

    @Override
    public boolean onInlineSuggestionsResponse(android.view.inputmethod.InlineSuggestionsResponse response) {
        if (Build.VERSION.SDK_INT < 30 || autofillRow == null) return false;
        final List<android.view.inputmethod.InlineSuggestion> list = response.getInlineSuggestions();
        final int gen = ++autofillGen;
        if (list.isEmpty()) { hideAutofill(); return true; }
        final View[] views = new View[list.size()];
        final int[] left = {list.size()};
        int w = getResources().getDisplayMetrics().widthPixels;
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            // pinned items (e.g. the password manager's key icon) keep their own small size
            android.util.Size size = new android.util.Size(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, (int) (40 * dp));
            try {
                list.get(i).inflate(this, size, getMainExecutor(), v -> {
                    if (gen != autofillGen) return;
                    views[idx] = v;
                    if (--left[0] == 0) showAutofill(views);
                });
            } catch (Exception e) {
                if (--left[0] == 0) showAutofill(views);
            }
        }
        return true;
    }

    private void showAutofill(View[] views) {
        autofillRow.removeAllViews();
        int shown = 0;
        for (View v : views) {
            if (v == null) continue;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, (int) (40 * dp));
            lp.setMargins((int) (3 * dp), 0, (int) (3 * dp), 0);
            autofillRow.addView(v, lp);
            shown++;
        }
        if (shown == 0) { hideAutofill(); return; }
        autofillBar.scrollTo(0, 0);
        autofillBar.setVisibility(View.VISIBLE);
        strip.setVisibility(View.INVISIBLE);
    }

    private void hideAutofill() {
        autofillGen++;
        if (autofillBar == null) return;
        autofillRow.removeAllViews();
        autofillBar.setVisibility(View.GONE);
        strip.setVisibility(View.VISIBLE);
    }

    // ================================================================= clipboard

    private void onClipChanged() {
        try {
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return;
            android.content.ClipDescription desc = d.getDescription();
            final android.net.Uri u = d.getItemAt(0).getUri();
            if (u != null && desc != null && desc.hasMimeType("image/*") && d.getItemAt(0).getText() == null) {
                if (prefs.incognito()) return;
                String mt = desc.getMimeTypeCount() > 0 ? desc.getMimeType(0) : "image/png";
                final String ext = mt.contains("jpeg") || mt.contains("jpg") ? ".jpg" : mt.contains("gif") ? ".gif" : mt.contains("webp") ? ".webp" : ".png";
                final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
                REC.execute(() -> {
                    try {
                        java.io.File dir = new java.io.File(getFilesDir(), "clipimg");
                        dir.mkdirs();
                        final String name = "clip_" + System.currentTimeMillis() + ext;
                        java.io.File out = new java.io.File(dir, name);
                        long total = 0;
                        try (java.io.InputStream in = getContentResolver().openInputStream(u);
                             java.io.OutputStream os = new java.io.FileOutputStream(out)) {
                            byte[] buf = new byte[16384]; int n;
                            while ((n = in.read(buf)) > 0) {
                                total += n;
                                if (total > 15L * 1024 * 1024) throw new java.io.IOException("too big");
                                os.write(buf, 0, n);
                            }
                        } catch (Exception e) { out.delete(); return; }
                        main.post(() -> {
                            prefs.addClipImage(name);
                            // drop files no longer referenced (older images beyond the 20 kept)
                            java.util.Set<String> keep = new java.util.HashSet<>();
                            for (Prefs.Clip c : prefs.clips()) if (c.img != null) keep.add(c.img);
                            java.io.File[] all = dir.listFiles();
                            if (all != null) for (java.io.File f : all) if (!keep.contains(f.getName())) { f.delete(); clipThumbs.remove(f.getName()); }
                            lastClipImg = name;
                            lastClipText = null;
                            lastClipTime = SystemClock.uptimeMillis();
                            if (panel == P_CLIP) refreshClips();
                            updateStrip();
                        });
                    } catch (Exception ignored) { }
                });
                return;
            }
            CharSequence t = d.getItemAt(0).coerceToText(this);
            if (t == null || t.length() == 0) return;
            String s = t.toString();
            if (!prefs.incognito()) prefs.addClip(s);
            lastClipText = s;
            lastClipImg = null;
            lastClipTime = SystemClock.uptimeMillis();
            lastClipFound = Business.detect(s);
            if (panel == P_CLIP) refreshClips();
            updateStrip();
        } catch (Exception ignored) { }
    }

    // ================================================================= voice

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Allow microphone access for voice typing");
            openSettings("mic");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("No speech service on this phone (install the Google app)");
            return;
        }
        commitComposing();
        stopVoice();
        voiceSession = true;
        voiceMisses = 0;
        lastVoiceChunk = null;
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) { }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float v) { }
            @Override public void onBufferReceived(byte[] bytes) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onError(int e) {
                boolean quiet = e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
                // keep listening through a pause; stop after two silent rounds in a row
                if (quiet && voiceSession && ++voiceMisses < 2 && recognizer != null) { listenAgain(); return; }
                listening = false;
                voiceSession = false;
                if (quiet && lastVoiceChunk == null) toast("Didn't catch that");
                updateStrip();
            }
            @Override public void onResults(Bundle b) {
                List<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                partialVoice = "";
                if (r != null && !r.isEmpty()) {
                    voiceMisses = 0;
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null) insertDictation(ic, r.get(0));
                }
                if (voiceSession && recognizer != null) { listenAgain(); return; }   // continuous: keep going until you tap stop
                listening = false;
                updateStrip();
            }
            @Override public void onPartialResults(Bundle b) {
                List<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty()) { partialVoice = r.get(0); updateStrip(); }
            }
            @Override public void onEvent(int i, Bundle bundle) { }
        });
        Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang != 0 ? "hi-IN" : prefs.voiceLang());
        it.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        it.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        if (prefs.bool("voiceoffline", false)) it.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        // give you time to think mid-sentence (services may cap this)
        it.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
        it.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L);
        voiceIntent = it;
        listening = true;
        partialVoice = "";
        updateStrip();
        recognizer.startListening(it);
    }

    private Intent voiceIntent;
    private boolean voiceSession;
    private int voiceMisses;
    /** What the last dictated phrase put in the box (for "delete that"). */
    private String lastVoiceChunk;

    private void listenAgain() {
        try { recognizer.startListening(voiceIntent); listening = true; updateStrip(); }
        catch (Exception e) { listening = false; voiceSession = false; updateStrip(); }
    }

    private static final String[][] SPOKEN = {
            {"new paragraph", "\n\n"}, {"new line", "\n"}, {"next line", "\n"},
            {"full stop", "."}, {"comma", ","}, {"question mark", "?"},
            {"exclamation mark", "!"}, {"exclamation point", "!"}, {"colon", ":"}, {"semicolon", ";"},
            {"hyphen", "-"}, {"open bracket", "("}, {"close bracket", ")"}, {"smiley face", "🙂"}, {"heart emoji", "❤️"}};

    /** Spoken punctuation ("comma", "new line"), "delete that", sentence capitals, spacing. */
    private void insertDictation(InputConnection ic, String said) {
        String t = said.trim();
        String low = t.toLowerCase();
        if (low.equals("delete that") || low.equals("scratch that") || low.equals("undo that")) {
            if (lastVoiceChunk != null) {
                CharSequence b = ic.getTextBeforeCursor(lastVoiceChunk.length(), 0);
                if (b != null && b.toString().equals(lastVoiceChunk)) ic.deleteSurroundingText(lastVoiceChunk.length(), 0);
                lastVoiceChunk = null;
            }
            return;
        }
        if (!prefs.voiceLang().startsWith("hi") && lang == 0) {
            for (String[] p : SPOKEN) t = t.replaceAll("(?i)\\s*\\b" + java.util.regex.Pattern.quote(p[0]) + "\\b\\s*", p[1].equals("\n") || p[1].equals("\n\n") || p[1].equals("(") ? " " + p[1] : p[1] + " ");
            t = t.replaceAll(" +([.,?!:;)])", "$1").replaceAll(" *\n *", "\n").replaceAll(" {2,}", " ").trim();
            // capital after . ? ! inside the phrase
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("([.?!]\\s+|\n)([a-z])").matcher(t);
            StringBuffer sb = new StringBuffer();
            while (m.find()) m.appendReplacement(sb, m.group(1) + m.group(2).toUpperCase());
            m.appendTail(sb);
            t = sb.toString();
        }
        if (t.isEmpty()) return;
        CharSequence before = ic.getTextBeforeCursor(3, 0);
        String bs = before == null ? "" : before.toString();
        boolean startOfSentence = bs.trim().isEmpty() || bs.trim().matches(".*[.?!]$") || bs.endsWith("\n");
        if (startOfSentence && Character.isLetter(t.charAt(0))) t = Character.toUpperCase(t.charAt(0)) + t.substring(1);
        boolean punctFirst = ".,?!:;)".indexOf(t.charAt(0)) >= 0;
        if (!bs.isEmpty() && !Character.isWhitespace(bs.charAt(bs.length() - 1)) && !punctFirst && t.charAt(0) != '\n') t = " " + t;
        ic.commitText(t, 1);
        lastVoiceChunk = t;
    }

    private void stopVoice() {
        boolean was = listening;
        listening = false;
        voiceSession = false;
        if (recognizer != null) {
            try { recognizer.cancel(); recognizer.destroy(); } catch (Exception ignored) { }
            recognizer = null;
        }
        if (was) updateStrip();
    }

    // ================================================================= misc

    private void openSettings(String section) {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (section != null) i.putExtra("section", section);
        startActivity(i);
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }
}
