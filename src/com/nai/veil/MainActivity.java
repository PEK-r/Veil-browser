package com.nai.veil;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.Manifest;
import android.content.pm.PackageManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.net.http.SslError;
import android.webkit.SslErrorHandler;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;

public class MainActivity extends Activity {

    private FrameLayout webContainer;
    private FrameLayout fullscreenContainer;
    private View scrim;
    private ImageView tabTransitionOverlay; // Add this

    private FrameLayout tabOverlay;
    private HorizontalScrollView tabHScroll;
    private LinearLayout tabGridContainer;
    private SideFadeOverlayView tabSideFadeOverlay;
    private final WeakHashMap<WebView, Bitmap> previewCache = new WeakHashMap<>();
    private final List<View> tabActionItems = new ArrayList<>();

    private FrameLayout orbContainer;
    private DropletBlobView orbBlob;
    private ImageButton orbButton;

    private LinearLayout bottomSheet;
    private WaveGlowView bottomWaveGlow;
    private EditText urlInput;
    private FrameLayout urlBarContainer;
    private ImageButton btnClear, btnShare, btnCopy;

    private boolean isIncognito = false;
    private static final int PERM_REQUEST_CODE = 1001;
    private android.webkit.PermissionRequest pendingWebPermission;
    private android.webkit.GeolocationPermissions.Callback pendingGeoCallback;
    private String pendingGeoOrigin;

    private final List<WebView> tabs = new ArrayList<>();
    private int currentTabIndex = -1;
    private WebView currentWebView;

    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private final Set<String> blockedHosts = new HashSet<>();
    private static final String HOME_URL = "https://search.brave.com";
    private static final String DEFAULT_SEARCH_URL = "https://search.brave.com/search?q=";
    private boolean isExpanded = false;
    private boolean isTabSwitcherOpen = false;
    private long lastBackPressed = 0;

    @Override
protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    );
    setContentView(R.layout.activity_main);

    ViewGroup root = (ViewGroup) ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
    root.setClipChildren(false);
    root.setClipToPadding(false);

    View xmlRoot = findViewById(R.id.webView);
    if (xmlRoot != null && xmlRoot.getParent() instanceof ViewGroup) {
        ViewGroup parent = (ViewGroup) xmlRoot.getParent();
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child != parent) {
                child.setVisibility(View.GONE);
            }
        }
    }

    webContainer = new FrameLayout(this);
    root.addView(webContainer, 0, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
    ));

    tabTransitionOverlay = new ImageView(this);
    tabTransitionOverlay.setScaleType(ImageView.ScaleType.CENTER_CROP);
    tabTransitionOverlay.setVisibility(View.GONE);
    webContainer.addView(tabTransitionOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
    ));

    scrim = new View(this);
    scrim.setBackgroundColor(Color.TRANSPARENT);
    scrim.setVisibility(View.GONE);
    scrim.setOnClickListener(v -> {
        if (isTabSwitcherOpen) {
            closeTabSwitcherAndRestoreBar();
        } else {
            collapseBottomBar();
        }
    });
    root.addView(scrim, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
    ));

    setupMinimalBottomBar(root);
    setupTabSwitcherOverlay(root);
    setupMinimalOrb(root);
    setupKeyboardUrlLift(root);

    fullscreenContainer = new FrameLayout(this);
    fullscreenContainer.setBackgroundColor(Color.BLACK);
    fullscreenContainer.setVisibility(View.GONE);
    root.addView(fullscreenContainer, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
    ));

    loadAdblockHosts();
    createNewTab(HOME_URL);
    handleIncomingIntent(getIntent()); // ✅ รับ link จากภายนอก
}

@Override
protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    handleIncomingIntent(intent);
}

private void handleIncomingIntent(Intent intent) {
    if (intent == null) return;
    if (!Intent.ACTION_VIEW.equals(intent.getAction())) return;
    android.net.Uri uri = intent.getData();
    if (uri == null) return;
    String url = uri.toString();
    if (currentWebView != null) {
        currentWebView.loadUrl(url);
    } else {
        createNewTab(url);
    }
}

  private void setupTabSwitcherOverlay(ViewGroup root) {
        tabOverlay = new FrameLayout(this);
        tabOverlay.setVisibility(View.GONE);
        tabOverlay.setBackgroundColor(Color.TRANSPARENT);
        tabOverlay.setElevation(20f);
        tabOverlay.setClipChildren(false);
        tabOverlay.setClipToPadding(false);
        tabOverlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        tabHScroll = new HorizontalScrollView(this) {
            private float rubberOffset = 0f;

            @Override
            protected float getLeftFadingEdgeStrength() {
                int maxFade = getHorizontalFadingEdgeLength();
                if (maxFade <= 0) return 0f;
                return Math.min(1f, Math.max(0f, (float) getScrollX() / maxFade));
            }

            @Override
            protected float getRightFadingEdgeStrength() {
                int maxFade = getHorizontalFadingEdgeLength();
                if (maxFade <= 0 || tabGridContainer == null) return 0f;
                int contentW = tabGridContainer.getWidth() + getPaddingLeft() + getPaddingRight();
                int maxScroll = Math.max(0, contentW - getWidth());
                int remaining = maxScroll - getScrollX();
                return Math.min(1f, Math.max(0f, (float) remaining / maxFade));
            }

            @Override
            protected void onOverScrolled(int scrollX, int scrollY, boolean clampedX, boolean clampedY) {
                super.onOverScrolled(scrollX, scrollY, clampedX, clampedY);
                if (clampedX) {
                    int maxScroll = tabGridContainer == null ? 0 :
                            Math.max(0, tabGridContainer.getWidth() - getWidth() + getPaddingLeft() + getPaddingRight());
                    if (scrollX <= 0) {
                        rubberOffset = Math.min(dp(56), Math.max(0f, rubberOffset + dp(9)));
                        setTranslationX(rubberOffset * 0.65f);
                    } else if (scrollX >= maxScroll) {
                        rubberOffset = Math.max(-dp(56), Math.min(0f, rubberOffset - dp(9)));
                        setTranslationX(rubberOffset * 0.65f);
                    }
                }
            }

            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                boolean handled = super.onTouchEvent(ev);
                if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                    rubberOffset = 0f;
                    animate().cancel();
                    animate()
                            .translationX(0f)
                            .setDuration(340)
                            .setInterpolator(new OvershootInterpolator(1.35f))
                            .start();
                }
                return handled;
            }
        };
        tabHScroll.setHorizontalScrollBarEnabled(false);
        tabHScroll.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        tabHScroll.setHorizontalFadingEdgeEnabled(true);
        tabHScroll.setVerticalFadingEdgeEnabled(false);
        tabHScroll.setFadingEdgeLength(dp(44));
        tabHScroll.setPadding(dp(16), 0, dp(16), 0);
        tabHScroll.setClipToPadding(true);

        int gridH = dp(282);
        FrameLayout.LayoutParams scrollLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                gridH,
                Gravity.BOTTOM
        );
        scrollLp.bottomMargin = dp(128);
        tabHScroll.setLayoutParams(scrollLp);

        tabGridContainer = new LinearLayout(this);
        tabGridContainer.setOrientation(LinearLayout.HORIZONTAL);
        tabGridContainer.setClipChildren(false);
        tabGridContainer.setClipToPadding(false);
        tabHScroll.addView(tabGridContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        tabOverlay.addView(tabHScroll);
        root.addView(tabOverlay);
  }

    private static class SideFadeOverlayView extends View {
        private final Paint leftPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SideFadeOverlayView(Context context) {
            super(context);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float fadeW = w * 0.22f;
            int edgeCol = 0xD80A0C10;
            int clearCol = 0x000A0C10;

            leftPaint.setShader(new LinearGradient(
                    0f, 0f, fadeW, 0f,
                    edgeCol, clearCol,
                    Shader.TileMode.CLAMP
            ));
            rightPaint.setShader(new LinearGradient(
                    w - fadeW, 0f, w, 0f,
                    clearCol, edgeCol,
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float fadeW = w * 0.22f;
            canvas.drawRect(0f, 0f, fadeW, h, leftPaint);
            canvas.drawRect(w - fadeW, 0f, w, h, rightPaint);
        }
    }

    private Bitmap getOrCaptureTabPreview(WebView tabView, boolean forceRefresh) {
        if (tabView == null) return null;
        if (!forceRefresh && previewCache.containsKey(tabView)) {
            Bitmap cached = previewCache.get(tabView);
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
        }
        int w = tabView.getWidth();
        int h = tabView.getHeight();
        if (w <= 0 || h <= 0) return null;

        int targetW = Math.max(1, w / 2);
        int targetH = Math.max(1, h / 2);
        Bitmap bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(bmp);
        c.scale(0.5f, 0.5f);
        tabView.draw(c);
        previewCache.put(tabView, bmp);
        return bmp;
    }

    private void openTabSwitcher() {
        if (isTabSwitcherOpen) return;
        isTabSwitcherOpen = true;
        hideKeyboard();

        if (currentWebView != null) {
            getOrCaptureTabPreview(currentWebView, true);
        }

        if (bottomWaveGlow != null) {
            bottomWaveGlow.setVisibility(View.VISIBLE);
            bottomWaveGlow.startWaveMotion();
            bottomWaveGlow.animate().cancel();
            bottomWaveGlow.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(1.4f))
                    .start();
        }

        if (bottomSheet != null) {
            bottomSheet.setVisibility(View.VISIBLE);
            bottomSheet.bringToFront();
            bottomSheet.animate().cancel();
            bottomSheet.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(280)
                    .setInterpolator(new OvershootInterpolator(0.8f))
                    .start();
        }

        if (urlBarContainer != null) {
            urlBarContainer.animate().cancel();
            urlBarContainer.animate()
                    .translationY(dp(120))
                    .alpha(0f)
                    .setDuration(200)
                    .setInterpolator(new AccelerateDecelerateInterpolator())
                    .withEndAction(() -> {
                        urlInput.clearFocus();
                        urlBarContainer.setVisibility(View.GONE);
                    })
                    .start();
        }

        tabGridContainer.removeAllViews();

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int cardW = (dm.widthPixels - dp(32) - dp(10)) / 2;
        int cardH = dp(136);

        int totalTabs = tabs.size();
        int cols = Math.max(2, (totalTabs + 1) / 2);

        for (int colIdx = 0; colIdx < cols; colIdx++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    cardW,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            if (colIdx > 0) colLp.leftMargin = dp(10);
            col.setLayoutParams(colLp);

            int topTabIndex = colIdx * 2;
            int bottomTabIndex = colIdx * 2 + 1;

            if (topTabIndex < totalTabs) {
                View topCard = createTabCard(tabs.get(topTabIndex), topTabIndex, cardW, cardH);
                LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(cardW, cardH);
                topLp.bottomMargin = dp(10);
                col.addView(topCard, topLp);
            }

            if (bottomTabIndex < totalTabs) {
                View bottomCard = createTabCard(tabs.get(bottomTabIndex), bottomTabIndex, cardW, cardH);
                col.addView(bottomCard, new LinearLayout.LayoutParams(cardW, cardH));
            } else if (topTabIndex < totalTabs) {
                View emptySlot = new View(this);
                col.addView(emptySlot, new LinearLayout.LayoutParams(cardW, cardH));
            }

            tabGridContainer.addView(col);
        }

        tabOverlay.setVisibility(View.VISIBLE);
        tabHScroll.setTranslationX(0f);
        tabHScroll.setAlpha(0f);
        tabHScroll.setTranslationY(dp(150));
        tabHScroll.scrollTo(0, 0);

        tabHScroll.animate().cancel();
        tabHScroll.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(320)
                .setInterpolator(new OvershootInterpolator(0.75f))
                .start();

        if (tabSideFadeOverlay != null) {
            tabSideFadeOverlay.bringToFront();
        }
        if (orbContainer != null) orbContainer.bringToFront();
    }

    private void showTabActions() {
    dismissTabActions();

    ViewGroup root = (ViewGroup) ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);

    DisplayMetrics dm = getResources().getDisplayMetrics();
    int centerX = dm.widthPixels / 2;
    int baseY = dm.heightPixels - dp(55);

    int[] icons = {R.drawable.ic_new_tab, R.drawable.ic_incognito};
    Runnable[] actions = {
        () -> {
            dismissTabActions();
            collapseBottomBar();
            createNewTab(HOME_URL);
            closeTabSwitcherAndRestoreBar();
            Toast.makeText(this, "Tab " + tabs.size(), Toast.LENGTH_SHORT).show();
        },
        () -> {
            dismissTabActions();
            collapseBottomBar();
            createIncognitoTab();
            closeTabSwitcherAndRestoreBar();
        }
    };

    int itemW = dp(48);
    int spacing = dp(68);

    for (int i = 0; i < icons.length; i++) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(icons[i]);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setAlpha(0.9f);

        final int idx = i;
        icon.setOnClickListener(v -> actions[idx].run());

        int offsetX = (i == 0) ? -spacing : spacing;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(itemW, itemW);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = centerX - itemW / 2 + offsetX;
        lp.topMargin = baseY;

        icon.setAlpha(0f);
        icon.setTranslationY(dp(30));
        root.addView(icon, lp);
        tabActionItems.add(icon);

        long delay = i * 60L;
        icon.animate().cancel();
        icon.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(300)
                .setInterpolator(new OvershootInterpolator(1.4f))
                .start();
    }
    }

private void dismissTabActions() {
    ViewGroup root = (ViewGroup) ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
    for (View v : tabActionItems) {
        v.animate().cancel();
        v.animate()
                .alpha(0f)
                .translationY(dp(20))
                .setDuration(160)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .withEndAction(() -> {
                    ViewGroup p = (ViewGroup) v.getParent();
                    if (p != null) p.removeView(v);
                })
                .start();
    }
    tabActionItems.clear();
}

    private void closeTabSwitcherAndRestoreBar() {
        if (!isTabSwitcherOpen) return;
        dismissTabActions();
        isTabSwitcherOpen = false;
        isExpanded = true;

        if (scrim != null) scrim.setVisibility(View.VISIBLE);

        if (tabHScroll != null) {
            tabHScroll.animate().cancel();
            tabHScroll.animate()
                    .alpha(0f)
                    .translationY(dp(150))
                    .setDuration(260)
                    .setInterpolator(new OvershootInterpolator(0.95f))
                    .withEndAction(() -> {
                        tabHScroll.setTranslationX(0f);
                        tabHScroll.setTranslationY(0f);
                        if (tabOverlay != null) tabOverlay.setVisibility(View.GONE);
                    })
                    .start();
        }

        if (bottomWaveGlow != null) {
            bottomWaveGlow.setVisibility(View.VISIBLE);
            bottomWaveGlow.startWaveMotion();
            bottomWaveGlow.animate().cancel();
            bottomWaveGlow.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(240)
                    .start();
        }

        if (bottomSheet != null) {
            bottomSheet.setVisibility(View.VISIBLE);
            bottomSheet.bringToFront();
            bottomSheet.animate().cancel();
            bottomSheet.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(260)
                    .setInterpolator(new OvershootInterpolator(1.1f))
                    .start();
        }

        if (urlBarContainer != null) {
            urlBarContainer.setVisibility(View.VISIBLE);
            urlBarContainer.bringToFront();
            urlBarContainer.setAlpha(0f);
            urlBarContainer.setTranslationY(dp(120));
            urlBarContainer.animate().cancel();
            urlBarContainer.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(260)
                    .setInterpolator(new OvershootInterpolator(1.2f))
                    .start();

            if (urlInput != null && currentWebView != null && currentWebView.getUrl() != null) {
                urlInput.setText(currentWebView.getUrl());
            }
        }

        if (orbContainer != null) orbContainer.bringToFront();
    }

    private void createIncognitoTab() {
    isIncognito = true;
    createNewTab(HOME_URL);
    isIncognito = false;
    Toast.makeText(this, "Incognito Mode", Toast.LENGTH_SHORT).show();
    }

    private View createTabCard(WebView tabView, int index, int widthPx, int heightPx) {
    FrameLayout card = new FrameLayout(this);
    card.setLayoutParams(new LinearLayout.LayoutParams(widthPx, heightPx));
    card.setBackgroundColor(0xFF1A1D24);
    card.setClipToOutline(true);
    card.setOutlineProvider(new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14));
        }
    });

    ImageView preview = new ImageView(this);
    preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
    preview.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
    ));
    Bitmap cachedBmp = getOrCaptureTabPreview(tabView, false);
    if (cachedBmp != null) {
        preview.setImageBitmap(cachedBmp);
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        preview.setRenderEffect(RenderEffect.createBlurEffect(11f, 11f, Shader.TileMode.CLAMP));
    }
    card.addView(preview);

    View dimLayer = new View(this);
    dimLayer.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
    ));

    // ✅ incognito = dim เข้มกว่าปกติ + สีม่วงเข้ม
    boolean isTabIncognito = "incognito".equals(tabView.getTag());
    dimLayer.setBackgroundColor(isTabIncognito ? 0x552A0040 : 0x380D0F14);
    card.addView(dimLayer);

    ImageView faviconView = new ImageView(this);
    int logoSize = dp(32);
    Bitmap favicon = tabView.getFavicon();
    if (favicon != null && !favicon.isRecycled()) {
        faviconView.setImageBitmap(Bitmap.createScaledBitmap(favicon, logoSize, logoSize, true));
        faviconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
    } else {
        faviconView.setImageResource(R.drawable.ic_veil_logo);
        faviconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    }
    card.addView(faviconView, new FrameLayout.LayoutParams(logoSize, logoSize, Gravity.CENTER));

    // ✅ แสดงไอคอน ∅ มุมซ้ายบนถ้าเป็น incognito
    if (isTabIncognito) {
        ImageView incognitoMark = new ImageView(this);
        incognitoMark.setImageResource(R.drawable.ic_incognito);
        incognitoMark.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        incognitoMark.setAlpha(0.75f);
        FrameLayout.LayoutParams markLp = new FrameLayout.LayoutParams(dp(18), dp(18),
                Gravity.TOP | Gravity.START);
        markLp.topMargin = dp(7);
        markLp.leftMargin = dp(7);
        card.addView(incognitoMark, markLp);
    }

    View closeBtn = new View(this) {
        private final Paint xp = new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override
        protected void onDraw(Canvas canvas) {
            xp.setColor(0xFFF2F4F8);
            xp.setStrokeWidth(dp(1));
            xp.setStrokeCap(Paint.Cap.ROUND);
            float pad = dp(7);
            canvas.drawLine(pad, pad, getWidth() - pad, getHeight() - pad, xp);
            canvas.drawLine(getWidth() - pad, pad, pad, getHeight() - pad, xp);
        }
    };
    FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
            dp(26), dp(26), Gravity.TOP | Gravity.END);
    closeLp.topMargin = dp(5);
    closeLp.rightMargin = dp(5);
    closeBtn.setOnClickListener(v -> {
        closeTab(index);
        isTabSwitcherOpen = false;
        openTabSwitcher();
    });
    card.addView(closeBtn, closeLp);

    card.setOnClickListener(v -> {
        switchToTab(index);
        closeTabSwitcherAndRestoreBar();
    });

    return card;
    }

    private void setupMinimalOrb(ViewGroup root) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int boxSize = dp(76);

        orbContainer = new FrameLayout(this);
        orbContainer.setClipChildren(false);
        orbContainer.setClipToPadding(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(boxSize, boxSize);
        lp.gravity = Gravity.TOP | Gravity.START;
        orbContainer.setLayoutParams(lp);
        orbContainer.setX(dm.widthPixels - boxSize - dp(16));
        orbContainer.setY(dm.heightPixels - boxSize - dp(104));
        orbContainer.setElevation(24f);

        orbBlob = new DropletBlobView(this);
        orbContainer.addView(orbBlob, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        orbButton = new ImageButton(this);
        orbButton.setBackgroundColor(Color.TRANSPARENT);
        orbButton.setImageResource(R.drawable.ic_veil_logo);
        orbButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        orbButton.setPadding(dp(20), dp(20), dp(20), dp(20));
        orbButton.setElevation(26f);
        orbContainer.addView(orbButton, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        root.addView(orbContainer);
        orbBlob.startSoftMotion();
        attachOrbTouch();
    }

    private void attachOrbTouch() {
        orbButton.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY, lastX, lastY;
            boolean dragged = false;
            final float threshold = dp(10);

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = lastX = event.getRawX();
                        downY = lastY = event.getRawY();
                        dragged = false;
                        orbContainer.animate().cancel();
                        orbContainer.animate()
                                .scaleX(0.92f)
                                .scaleY(0.92f)
                                .setDuration(90)
                                .setInterpolator(new AccelerateDecelerateInterpolator())
                                .start();
                        orbBlob.setPressedSquish(true);
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - lastX;
                        float dy = event.getRawY() - lastY;
                        if (Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > threshold) {
                            dragged = true;
                        }
                        if (dragged) {
                            orbContainer.setX(orbContainer.getX() + dx);
                            orbContainer.setY(orbContainer.getY() + dy);
                            orbBlob.applyDragPull(dx, dy);
                        }
                        lastX = event.getRawX();
                        lastY = event.getRawY();
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        orbBlob.setPressedSquish(false);
                        orbBlob.releaseDragPull();
                        orbContainer.animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setInterpolator(new OvershootInterpolator(1.5f))
                                .setDuration(220)
                                .start();

                        if (!dragged) {
                            if (isTabSwitcherOpen) {
                                closeTabSwitcherAndRestoreBar();
                            } else if (isExpanded) {
                                collapseBottomBar();
                            } else {
                                expandBottomBar();
                            }
                        } else {
                            snapToEdge(orbContainer);
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void snapToEdge(final View target) {
        if (target == null) return;
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        float margin = dp(16);
        float targetX = (target.getX() + (target.getWidth() / 2f) < metrics.widthPixels / 2f)
                ? margin
                : metrics.widthPixels - target.getWidth() - margin;
        float clampedY = Math.max(dp(44), Math.min(target.getY(), metrics.heightPixels - target.getHeight() - dp(48)));
        target.animate()
                .x(targetX)
                .y(clampedY)
                .setInterpolator(new OvershootInterpolator(1.45f))
                .setDuration(300)
                .start();
    }

    private void setupMinimalBottomBar(ViewGroup root) {
        bottomWaveGlow = new WaveGlowView(this);
        FrameLayout.LayoutParams glowLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(230)
        );
        glowLp.gravity = Gravity.BOTTOM;
        bottomWaveGlow.setLayoutParams(glowLp);
        bottomWaveGlow.setTranslationY(dp(230));
        bottomWaveGlow.setAlpha(0f);
        bottomWaveGlow.setVisibility(View.GONE);
        bottomWaveGlow.setElevation(18f);
        root.addView(bottomWaveGlow);

        bottomSheet = new LinearLayout(this);
        bottomSheet.setOrientation(LinearLayout.VERTICAL);
        bottomSheet.setGravity(Gravity.CENTER_HORIZONTAL);
        bottomSheet.setPadding(dp(20), dp(12), dp(20), dp(34));
        bottomSheet.setElevation(22f);
        bottomSheet.setVisibility(View.GONE);
        bottomSheet.setAlpha(0f);
        bottomSheet.setTranslationY(dp(120));
        bottomSheet.setClipChildren(false);
        bottomSheet.setClipToPadding(false);

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        sheetLp.gravity = Gravity.BOTTOM;
        bottomSheet.setLayoutParams(sheetLp);

        urlBarContainer = new FrameLayout(this);
        FrameLayout.LayoutParams urlBarLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52),
                Gravity.BOTTOM
        );
        urlBarLp.leftMargin = dp(20);
        urlBarLp.rightMargin = dp(20);
        urlBarLp.bottomMargin = dp(94);
        urlBarContainer.setLayoutParams(urlBarLp);
        urlBarContainer.setBackgroundResource(R.drawable.curved_url_pill);
        urlBarContainer.setVisibility(View.GONE);
        urlBarContainer.setAlpha(0f);
        urlBarContainer.setTranslationY(dp(120));
        urlBarContainer.setElevation(26f);

        urlInput = new EditText(this);
        FrameLayout.LayoutParams inputLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        inputLp.rightMargin = dp(100);
        urlInput.setLayoutParams(inputLp);
        urlInput.setBackgroundColor(Color.TRANSPARENT);
        urlInput.setPadding(dp(18), 0, dp(10), 0);
        urlInput.setSingleLine(true);
        urlInput.setHint("Search or enter URL");
        urlInput.setHintTextColor(0x88181A1F);
        urlInput.setTextColor(0xFF121418);
        urlInput.setTextSize(14.5f);
        urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlInput.setHorizontalFadingEdgeEnabled(true);
        urlInput.setFadingEdgeLength(dp(20));

        urlInput.setTextCursorDrawable(new android.graphics.drawable.Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float cx = b.exactCenterX();
                float halfW = 0.75f;
                float r = halfW;
                p.setShader(new LinearGradient(
                        cx, b.top,
                        cx, b.bottom,
                        new int[]{0x22121418, 0xFF121418, 0x22121418},
                        new float[]{0f, 0.5f, 1f},
                        Shader.TileMode.CLAMP
                ));
                canvas.drawRoundRect(cx - halfW, b.top, cx + halfW, b.bottom, r, r, p);
            }

            @Override
            public void setAlpha(int a) { p.setAlpha(a); }

            @Override
            public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }

            @Override
            public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        });

        try {
            java.lang.reflect.Field fEditor = android.widget.TextView.class.getDeclaredField("mEditor");
            fEditor.setAccessible(true);
            Object editor = fEditor.get(urlInput);

            android.graphics.drawable.Drawable empty = new android.graphics.drawable.Drawable() {
                @Override public void draw(Canvas c) {}
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
                @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSPARENT; }
            };

            for (String name : new String[]{"mSelectHandleLeft", "mSelectHandleRight", "mSelectHandleCenter"}) {
                try {
                    java.lang.reflect.Field f = editor.getClass().getDeclaredField(name);
                    f.setAccessible(true);
                    f.set(editor, empty);
                } catch (NoSuchFieldException ignored) {}
            }
        } catch (Exception ignored) {}

        urlInput.setOnEditorActionListener((v, actionId, event) -> {
            boolean isEnter = event != null
                    && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER
                    && event.getAction() == android.view.KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || isEnter) {
                String raw = urlInput.getText().toString().trim();
                if (!raw.isEmpty() && currentWebView != null) {
                    String target = resolveInputToUrl(raw);
                    urlInput.setText(target);
                    currentWebView.loadUrl(target);
                    collapseBottomBar();
                }
                return true;
            }
            return false;
        });
        urlBarContainer.addView(urlInput);

        LinearLayout actionGroup = new LinearLayout(this);
        actionGroup.setOrientation(LinearLayout.HORIZONTAL);
        actionGroup.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams actionLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END
        );
        actionLp.rightMargin = dp(10);
        actionGroup.setLayoutParams(actionLp);

        btnCopy = new ImageButton(this);
        btnCopy.setBackgroundColor(Color.TRANSPARENT);
        btnCopy.setImageResource(R.drawable.ic_copy);
        btnCopy.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnCopy.setOnClickListener(v -> {
            ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cb != null && currentWebView != null && currentWebView.getUrl() != null) {
                cb.setPrimaryClip(ClipData.newPlainText("URL", currentWebView.getUrl()));
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
            }
        });
        actionGroup.addView(btnCopy, new LinearLayout.LayoutParams(dp(30), dp(40)));

        btnShare = new ImageButton(this);
        btnShare.setBackgroundColor(Color.TRANSPARENT);
        btnShare.setImageResource(R.drawable.ic_share);
        btnShare.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnShare.setOnClickListener(v -> {
            if (currentWebView != null && currentWebView.getUrl() != null) {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, currentWebView.getUrl());
                startActivity(Intent.createChooser(i, "Share"));
            }
        });
        actionGroup.addView(btnShare, new LinearLayout.LayoutParams(dp(30), dp(40)));

        btnClear = new ImageButton(this);
        btnClear.setBackgroundColor(Color.TRANSPARENT);
        btnClear.setImageResource(R.drawable.ic_close);
        btnClear.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnClear.setOnClickListener(v -> {
            urlInput.setText("");
            urlInput.requestFocus();
        });
        actionGroup.addView(btnClear, new LinearLayout.LayoutParams(dp(30), dp(40)));

        urlBarContainer.addView(actionGroup);
        root.addView(urlBarContainer);

        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        rowLp.topMargin = dp(14);
        iconRow.setLayoutParams(rowLp);

        addLegacyIconButton(iconRow, R.drawable.ic_back, () -> {
            if (currentWebView != null && currentWebView.canGoBack()) currentWebView.goBack();
        });
        addLegacyIconButton(iconRow, R.drawable.ic_forward, () -> {
            if (currentWebView != null && currentWebView.canGoForward()) currentWebView.goForward();
        });
        addLegacyIconButton(iconRow, R.drawable.ic_reload, () -> {
            if (currentWebView != null) currentWebView.reload();
        });
        addLegacyIconButton(iconRow, R.drawable.ic_home, () -> {
            if (currentWebView != null) currentWebView.loadUrl(HOME_URL);
        });
        addLegacyIconButton(iconRow, R.drawable.ic_tabs, () -> {
            if (isTabSwitcherOpen) {
                closeTabSwitcherAndRestoreBar();
                dismissTabActions();
            } else {
                openTabSwitcher();
                showTabActions();
            }
        });

        bottomSheet.addView(iconRow);
        root.addView(bottomSheet);
    }

    private void addLegacyIconButton(LinearLayout parent, int iconRes, Runnable onClick) {
        ImageButton btn = new ImageButton(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        btn.setLayoutParams(lp);
        btn.setBackgroundColor(Color.TRANSPARENT);
        btn.setImageResource(iconRes);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setOnClickListener(v -> {
            v.animate().cancel();
            v.animate()
                    .scaleX(0.74f)
                    .scaleY(0.74f)
                    .setDuration(75)
                    .setInterpolator(new AccelerateDecelerateInterpolator())
                    .withEndAction(() -> v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setInterpolator(new OvershootInterpolator(1.9f))
                            .setDuration(220)
                            .start())
                    .start();
            onClick.run();
        });
        parent.addView(btn);
    }

    private void setKeepScreenOn(boolean keepOn) {
        android.view.Window w = getWindow();
        if (w == null) return;
        if (keepOn) {
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void setupKeyboardUrlLift(View root) {
        if (urlBarContainer == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                int imeHeight = insets.getInsets(WindowInsets.Type.ime()).bottom;
                liftUrlBar(imeHeight);
                return insets;
            });
        } else {
            urlInput.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus) {
                    liftUrlBar(0);
                }
            });
        }
    }

    private void liftUrlBar(int imeHeightPx) {
        if (isTabSwitcherOpen || urlBarContainer == null || !isExpanded || urlBarContainer.getVisibility() != View.VISIBLE) return;
        float targetTy = 0f;
        if (imeHeightPx > 0) {
            targetTy = -Math.max(0f, imeHeightPx - dp(94) + dp(12));
        }
        urlBarContainer.animate().cancel();
        urlBarContainer.animate()
                .translationY(targetTy)
                .setDuration(260)
                .setInterpolator(new OvershootInterpolator(0.85f))
                .start();
    }

    private void expandBottomBar() {
        if (isExpanded) return;
        isExpanded = true;
        isTabSwitcherOpen = false;
        if (tabOverlay != null) tabOverlay.setVisibility(View.GONE);

        scrim.setVisibility(View.VISIBLE);
        bottomWaveGlow.setVisibility(View.VISIBLE);
        bottomSheet.setVisibility(View.VISIBLE);
        urlBarContainer.setVisibility(View.VISIBLE);
        bottomWaveGlow.startWaveMotion();

        bottomWaveGlow.animate().cancel();
        bottomSheet.animate().cancel();
        urlBarContainer.animate().cancel();

        bottomWaveGlow.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(280)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .start();

        bottomSheet.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(300)
                .setInterpolator(new OvershootInterpolator(1.05f))
                .start();

        urlBarContainer.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(300)
                .setInterpolator(new OvershootInterpolator(1.05f))
                .start();

        if (currentWebView != null && currentWebView.getUrl() != null) {
            urlInput.setText(currentWebView.getUrl());
        }
    }

    private void collapseBottomBar() {
        if (!isExpanded && !isTabSwitcherOpen && urlBarContainer.getVisibility() != View.VISIBLE && bottomSheet.getVisibility() != View.VISIBLE) {
            return;
        }
        isExpanded = false;
        isTabSwitcherOpen = false;
        hideKeyboard();

        if (tabOverlay != null && tabOverlay.getVisibility() == View.VISIBLE) {
            tabHScroll.animate().cancel();
            tabHScroll.animate()
                    .alpha(0f)
                    .translationY(dp(120))
                    .setDuration(180)
                    .withEndAction(() -> tabOverlay.setVisibility(View.GONE))
                    .start();
        }

        bottomWaveGlow.animate().cancel();
        bottomSheet.animate().cancel();
        urlBarContainer.animate().cancel();

        bottomWaveGlow.animate()
                .translationY(dp(230))
                .alpha(0f)
                .setDuration(220)
                .withEndAction(() -> {
                    bottomWaveGlow.stopWaveMotion();
                    bottomWaveGlow.setVisibility(View.GONE);
                })
                .start();

        bottomSheet.animate()
                .translationY(dp(120))
                .alpha(0f)
                .setDuration(220)
                .withEndAction(() -> {
                    bottomSheet.setVisibility(View.GONE);
                    scrim.setVisibility(View.GONE);
                })
                .start();

        urlBarContainer.animate()
                .translationY(dp(120))
                .alpha(0f)
                .setDuration(220)
                .withEndAction(() -> {
                    urlInput.clearFocus();
                    urlBarContainer.setTranslationY(dp(120));
                    urlBarContainer.setVisibility(View.GONE);
                })
                .start();
    }

    private String resolveInputToUrl(String rawInput) {
        if (rawInput == null) {
            return DEFAULT_SEARCH_URL;
        }
        String text = rawInput.trim();
        if (text.isEmpty()) {
            return DEFAULT_SEARCH_URL;
        }

        if (text.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) {
            return text;
        }

        boolean hasWhitespace = text.matches(".*\\s+.*");
        boolean looksLikeDomain = !hasWhitespace && text.matches(
                "^([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}([:/?#].*)?$"
        );
        boolean looksLikeLocalhost = !hasWhitespace && text.matches(
                "^(localhost|(\\d{1,3}\\.){3}\\d{1,3})(:\\d+)?([/?#].*)?$"
        );

        if (looksLikeDomain || looksLikeLocalhost) {
            return "https://" + text;
        }

        try {
            return DEFAULT_SEARCH_URL + java.net.URLEncoder.encode(text, "UTF-8");
        } catch (Exception e) {
            return DEFAULT_SEARCH_URL + android.net.Uri.encode(text);
        }
    }

    private void hideKeyboard() {
        if (urlInput != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(urlInput.getWindowToken(), 0);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static class DropletBlobView extends View {
        private static final int POINTS = 12;
        private final Paint outerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Random rng = new Random();
        private final Handler h = new Handler(Looper.getMainLooper());

        private final float[] waveAmp = new float[POINTS];
        private final float[] waveSpeed = new float[POINTS];
        private final float[] wavePhase = new float[POINTS];
        private float pullX = 0f;
        private float pullY = 0f;
        private float curPullX = 0f;
        private float curPullY = 0f;
        private float squish = 0f;
        private float targetSquish = 0f;
        private float globalPhase = 0f;
        private boolean running = false;

        DropletBlobView(Context context) {
            super(context);
            for (int i = 0; i < POINTS; i++) {
                waveAmp[i] = 1.4f + rng.nextFloat() * 1.4f;
                waveSpeed[i] = 0.025f + rng.nextFloat() * 0.015f;
                wavePhase[i] = rng.nextFloat() * (float) (Math.PI * 2.0);
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f;
            float cy = h / 2f;
            float r = Math.min(w, h) * 0.46f;
            outerPaint.setShader(new RadialGradient(
                    cx, cy, r,
                    new int[]{0x5CFFFFFF, 0x26FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.65f, 1f},
                    Shader.TileMode.CLAMP
            ));
            corePaint.setShader(new RadialGradient(
                    cx - r * 0.16f, cy - r * 0.18f, r * 0.72f,
                    new int[]{0x42FFFFFF, 0x10FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.6f, 1f},
                    Shader.TileMode.CLAMP
            ));
        }

        void startSoftMotion() {
            if (running) return;
            running = true;
            tick();
        }

        void stopSoftMotion() {
            running = false;
            h.removeCallbacksAndMessages(null);
        }

        void setPressedSquish(boolean pressed) {
            targetSquish = pressed ? 1f : 0f;
        }

        void applyDragPull(float dx, float dy) {
            pullX = Math.max(-12f, Math.min(12f, pullX + dx * 0.45f));
            pullY = Math.max(-12f, Math.min(12f, pullY + dy * 0.45f));
        }

        void releaseDragPull() {
            pullX = 0f;
            pullY = 0f;
        }

        private void tick() {
            if (!running) return;
            globalPhase += 0.032f;
            for (int i = 0; i < POINTS; i++) {
                wavePhase[i] += waveSpeed[i];
            }
            squish += (targetSquish - squish) * 0.14f;
            pullX *= 0.88f;
            pullY *= 0.88f;
            curPullX += (pullX - curPullX) * 0.18f;
            curPullY += (pullY - curPullY) * 0.18f;
            invalidate();
            h.postDelayed(this::tick, 16L);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float cx = w / 2f + curPullX * 0.35f;
            float cy = h / 2f + curPullY * 0.35f;
            float baseR = Math.min(w, h) * 0.34f;

            drawSmoothBlob(canvas, path, outerPaint, cx, cy, baseR * (1f - squish * 0.06f), 1f);
            drawSmoothBlob(canvas, path, corePaint, cx - curPullX * 0.2f, cy - curPullY * 0.2f, baseR * 0.78f, -0.7f);
        }

        private void drawSmoothBlob(Canvas canvas, Path outPath, Paint paint,
                                      float cx, float cy, float baseR, float dir) {
            float[] px = new float[POINTS];
            float[] py = new float[POINTS];
            for (int i = 0; i < POINTS; i++) {
                double angle = (Math.PI * 2.0 * i) / POINTS;
                float ripple = (float) Math.sin(wavePhase[i] + globalPhase * dir) * waveAmp[i];
                float breath = (float) Math.cos(globalPhase * 0.8f + i * 0.5f) * 1.1f;
                float dirPull = (float) (Math.cos(angle) * curPullX * 0.4f + Math.sin(angle) * curPullY * 0.4f);
                float r = baseR + ripple + breath + dirPull;
                px[i] = cx + (float) Math.cos(angle) * r;
                py[i] = cy + (float) Math.sin(angle) * r;
            }

            outPath.reset();
            outPath.moveTo((px[POINTS - 1] + px[0]) * 0.5f, (py[POINTS - 1] + py[0]) * 0.5f);
            for (int i = 0; i < POINTS; i++) {
                int next = (i + 1) % POINTS;
                outPath.quadTo(px[i], py[i], (px[i] + px[next]) * 0.5f, (py[i] + py[next]) * 0.5f);
            }
            outPath.close();
            canvas.drawPath(outPath, paint);
        }
    }

    private static class WaveGlowView extends View {
        private final Paint wavePaint1 = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wavePaint2 = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path1 = new Path();
        private final Path path2 = new Path();
        private final Handler h = new Handler(Looper.getMainLooper());

        private float phase1 = 0f;
        private float phase2 = 2.0f;
        private float breathPhase = 0f;
        private boolean running = false;

        WaveGlowView(Context context) {
            super(context);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            wavePaint1.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{0x00FFFFFF, 0x45FFFFFF, 0xB8FFFFFF},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            wavePaint2.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{0x00FFFFFF, 0x30E8F1FF, 0x88FFFFFF},
                    new float[]{0f, 0.6f, 1f},
                    Shader.TileMode.CLAMP
            ));
        }

        void startWaveMotion() {
            if (running) return;
            running = true;
            tickWave();
        }

        void stopWaveMotion() {
            running = false;
            h.removeCallbacksAndMessages(null);
        }

        private void tickWave() {
            if (!running) return;
            phase1 += 0.036f;
            phase2 -= 0.028f;
            breathPhase += 0.022f;
            invalidate();
            h.postDelayed(this::tickWave, 16L);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float amp1 = 18f + (float) Math.sin(breathPhase) * 5f;
            float amp2 = 13f + (float) Math.cos(breathPhase * 0.85f) * 4f;
            float floatLift1 = (float) Math.sin(breathPhase * 0.7f) * 6f;
            float floatLift2 = (float) Math.cos(breathPhase * 0.6f) * 5f;

            float baseY1 = h * 0.45f + floatLift1;
            path1.reset();
            path1.moveTo(0f, h);
            int step = Math.max(8, w / 48);
            for (int x = 0; x <= w + step; x += step) {
                float nx = (float) x / w;
                float y = baseY1
                        + (float) Math.sin(nx * Math.PI * 2.0 + phase1) * amp1
                        + (float) Math.sin(nx * Math.PI * 4.0 - phase1 * 0.65f) * (amp1 * 0.25f);
                path1.lineTo(x, y);
            }
            path1.lineTo(w, h);
            path1.close();
            canvas.drawPath(path1, wavePaint1);

            float baseY2 = h * 0.56f + floatLift2;
            path2.reset();
            path2.moveTo(0f, h);
            for (int x = 0; x <= w + step; x += step) {
                float nx = (float) x / w;
                float y = baseY2
                        + (float) Math.cos(nx * Math.PI * 2.0 + phase2) * amp2
                        + (float) Math.sin(nx * Math.PI * 3.0 + phase2 * 0.55f) * (amp2 * 0.28f);
                path2.lineTo(x, y);
            }
            path2.lineTo(w, h);
            path2.close();
            canvas.drawPath(path2, wavePaint2);
        }
    }

    private WebView buildConfiguredWebView() {
        WebView wv = new WebView(this);
        wv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        WebSettings settings = wv.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(!isIncognito);  
        settings.setDatabaseEnabled(!isIncognito); 
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);

        settings.setUserAgentString(
    "Mozilla/5.0 (Linux; Android 16; Mobile) " +
    "AppleWebKit/537.36 (KHTML, like Gecko) " +
    "Chrome/124.0.0.0 Mobile Safari/537.36"
);

        if (isIncognito) {
        wv.setTag("incognito");                    
        android.webkit.CookieManager.getInstance().setAcceptCookie(false);
        }

        wv.setWebChromeClient(new VeilWebChromeClient());
        wv.setWebViewClient(new VeilWebViewClient());

        wv.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
    android.app.DownloadManager.Request request = 
        new android.app.DownloadManager.Request(android.net.Uri.parse(url));
    request.setNotificationVisibility(
        android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
    request.setDestinationInExternalPublicDir(
        android.os.Environment.DIRECTORY_DOWNLOADS, 
        android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType));
    android.app.DownloadManager dm = 
        (android.app.DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
    if (dm != null) dm.enqueue(request);
    Toast.makeText(MainActivity.this, "Downloading...", Toast.LENGTH_SHORT).show();
});
        return wv;
    }

    private void createNewTab(String url) {
        WebView newTab = buildConfiguredWebView();
        tabs.add(newTab);
        switchToTab(tabs.size() - 1);
        newTab.loadUrl(url);
    }

    private void switchToTab(int index) {
      collapseBottomBar();
    if (index < 0 || index >= tabs.size()) return;

    webContainer.setBackgroundColor(Color.BLACK);

    if (currentWebView != null) {
        Bitmap preview = getOrCaptureTabPreview(currentWebView, true);
        if (preview != null) {
            tabTransitionOverlay.setImageBitmap(preview);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                tabTransitionOverlay.setRenderEffect(
                    RenderEffect.createBlurEffect(20f, 20f, Shader.TileMode.CLAMP));
            }
        } else {
            tabTransitionOverlay.setImageBitmap(null);
            tabTransitionOverlay.setBackgroundColor(Color.BLACK);
        }
        tabTransitionOverlay.setAlpha(1f);
        tabTransitionOverlay.setVisibility(View.VISIBLE);
    }

    currentTabIndex = index;
    currentWebView = tabs.get(index);

    // ล้าง views และ add ใหม่ โดยให้ overlay อยู่บนสุด
    webContainer.removeAllViews();
    webContainer.addView(currentWebView);
    webContainer.addView(tabTransitionOverlay);

    currentWebView.setVisibility(View.VISIBLE);
    if (urlInput != null && currentWebView.getUrl() != null) {
        urlInput.setText(currentWebView.getUrl());
    }

    // ✅ Fade out overlay หลังจาก WebView ใหม่มีเวลา render
    tabTransitionOverlay.animate().cancel();
    tabTransitionOverlay.animate()
            .alpha(0f)
            .setStartDelay(80)   // ให้ WebView render ก่อน
            .setDuration(250)
            .setInterpolator(new DecelerateInterpolator(1.5f))
            .withEndAction(() -> {
                tabTransitionOverlay.setVisibility(View.GONE);
                tabTransitionOverlay.setImageBitmap(null);
                tabTransitionOverlay.setBackgroundColor(Color.TRANSPARENT);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    tabTransitionOverlay.setRenderEffect(null); // ✅ เคลียร์ blur ด้วย
                }
            })
            .start();
    }

    private void closeTab(int index) {
    if (tabs.size() <= 1) {
        currentWebView.loadUrl(HOME_URL);
        return;
    }
    WebView target = tabs.remove(index);
    previewCache.remove(target);

    int nextIndex = Math.min(index, tabs.size() - 1);
    switchToTab(nextIndex); // ✅ switch ก่อน

    target.destroy();       // ✅ destroy ทีหลัง
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            new VeilWebChromeClient().onHideCustomView();
            return;
        }
        if (isTabSwitcherOpen) {
            closeTabSwitcherAndRestoreBar();
            return;
        }
        if (isExpanded) {
            collapseBottomBar();
        } else if (currentWebView != null && currentWebView.canGoBack()) {
            currentWebView.goBack();
        } else {
            if (System.currentTimeMillis() - lastBackPressed < 2000) {
                finish();
            } else {
                Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show();
            }
            lastBackPressed = System.currentTimeMillis();
        }
    }

    private void loadAdblockHosts() {
        try {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(getAssets().open("adblock_hosts.txt")));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim().toLowerCase();
                if (!line.isEmpty() && !line.startsWith("#")) {
                    if (line.startsWith("*.")) line = line.substring(2);
                    blockedHosts.add(line);
                }
            }
            reader.close();
        } catch (Exception ignored) {
        }
    }

    private boolean isWhitelistedDomain(String host) {
    return host.equals("google.com") || host.endsWith(".google.com")
            || host.equals("gstatic.com") || host.endsWith(".gstatic.com")
            || host.equals("googleapis.com") || host.endsWith(".googleapis.com")
            || host.equals("youtube.com") || host.endsWith(".youtube.com")
            || host.equals("youtu.be") || host.endsWith(".youtu.be")
            || host.equals("ytimg.com") || host.endsWith(".ytimg.com")
            || host.equals("googlevideo.com") || host.endsWith(".googlevideo.com")
            || host.equals("github.com") || host.endsWith(".github.com")
            || host.equals("githubusercontent.com") || host.endsWith(".githubusercontent.com")
            || host.equals("githubassets.com") || host.endsWith(".githubassets.com")
            || host.equals("githubstatus.com") || host.endsWith(".githubstatus.com");
    }

    private boolean isBlockedHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase();
        if (isWhitelistedDomain(h)) return false;
        if (blockedHosts.contains(h)) return true;

        int dotIndex = h.indexOf('.');
        while (dotIndex != -1) {
            h = h.substring(dotIndex + 1);
            if (isWhitelistedDomain(h)) return false;
            if (blockedHosts.contains(h)) return true;
            dotIndex = h.indexOf('.');
        }
        return false;
    }

    private class VeilWebViewClient extends WebViewClient {
    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        if (request == null || request.getUrl() == null) return null;
        if (isBlockedHost(request.getUrl().getHost())) {
            return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
        }
        return null;
    }

    @Override
public void onReceivedError(WebView view, android.webkit.WebResourceRequest request,
        android.webkit.WebResourceError error) {
    super.onReceivedError(view, request, error);
    if (request.isForMainFrame()) {
        Toast.makeText(this_(), 
            "Error " + error.getErrorCode() + ": " + error.getDescription(),
            Toast.LENGTH_LONG).show();
    }
}

    @Override
    public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler, android.net.http.SslError error) {
        String reason;
        switch (error.getPrimaryError()) {
            case android.net.http.SslError.SSL_EXPIRED:
                reason = "Certificate has expired";
                break;
            case android.net.http.SslError.SSL_UNTRUSTED:
                reason = "Certificate is not trusted";
                break;
            case android.net.http.SslError.SSL_IDMISMATCH:
                reason = "Certificate hostname mismatch";
                break;
            case android.net.http.SslError.SSL_NOTYETVALID:
                reason = "Certificate is not yet valid";
                break;
            default:
                reason = "Unknown SSL error";
                break;
        }

        String host = error.getUrl();

        FrameLayout overlay = new FrameLayout(this_());
        overlay.setBackgroundColor(0xFF0A0C10);

        LinearLayout content = new LinearLayout(this_());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(32), 0, dp(32), 0);
        content.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        ImageView icon = new ImageView(this_());
        icon.setImageResource(R.drawable.ic_incognito);
        icon.setAlpha(0.5f);
        icon.setColorFilter(0xFFFF6B6B, android.graphics.PorterDuff.Mode.SRC_IN);
        content.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        android.widget.TextView titleView = new android.widget.TextView(this_());
        titleView.setText("Connection not secure");
        titleView.setTextColor(0xFFF2F4F8);
        titleView.setTextSize(17f);
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleLp.topMargin = dp(16);
        content.addView(titleView, titleLp);

        android.widget.TextView reasonView = new android.widget.TextView(this_());
        reasonView.setText(reason);
        reasonView.setTextColor(0x88F2F4F8);
        reasonView.setTextSize(13.5f);
        reasonView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams reasonLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        reasonLp.topMargin = dp(8);
        content.addView(reasonView, reasonLp);

        LinearLayout btnRow = new LinearLayout(this_());
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        btnRowLp.topMargin = dp(32);
        btnRow.setLayoutParams(btnRowLp);

        android.widget.Button btnBack = new android.widget.Button(this_());
        btnBack.setText("Go back");
        btnBack.setTextColor(0xFFF2F4F8);
        btnBack.setBackgroundColor(Color.TRANSPARENT);
        btnBack.setTextSize(14f);
        btnBack.setOnClickListener(v -> {
            handler.cancel();
            ViewGroup root = (ViewGroup) ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
            root.removeView(overlay);
            if (view.canGoBack()) {
                view.goBack();
            }
        });
        btnRow.addView(btnBack, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.Button btnProceed = new android.widget.Button(this_());
        btnProceed.setText("Proceed anyway");
        btnProceed.setTextColor(0xFFFF6B6B);
        btnProceed.setBackgroundColor(Color.TRANSPARENT);
        btnProceed.setTextSize(14f);
        btnProceed.setOnClickListener(v -> {
            handler.proceed();
            ViewGroup root = (ViewGroup) ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
            root.removeView(overlay);
        });
        btnRow.addView(btnProceed, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        content.addView(btnRow);
        overlay.addView(content);

        ViewGroup root = (ViewGroup) ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
        root.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(220).start();
    }

    @Override
    public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
        super.onPageStarted(view, url, favicon);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (tabTransitionOverlay != null && tabTransitionOverlay.getVisibility() == View.VISIBLE) {
                tabTransitionOverlay.animate()
                        .alpha(0f)
                        .setDuration(300)
                        .withEndAction(() -> {
                            tabTransitionOverlay.setVisibility(View.GONE);
                            tabTransitionOverlay.setImageDrawable(null);
                            tabTransitionOverlay.setBackgroundColor(Color.TRANSPARENT);
                        })
                        .start();
            }
        }, 1500);
    }

    @Override
    public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        if (detail != null && detail.didCrash()) {
            view.reload();
        }
        return true;
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        super.onPageFinished(view, url);
        if (view == currentWebView) {
            if (tabTransitionOverlay.getVisibility() == View.VISIBLE) {
                tabTransitionOverlay.animate()
                        .alpha(0f)
                        .setDuration(300)
                        .withEndAction(() -> {
                            tabTransitionOverlay.setVisibility(View.GONE);
                            tabTransitionOverlay.setImageDrawable(null);
                            tabTransitionOverlay.setBackgroundColor(Color.TRANSPARENT);
                        })
                        .start();
            }
        }
        view.evaluateJavascript(
                "(function(){try{" +
                "var s=document.createElement('style');" +
                "s.textContent='ins.adsbygoogle,[id^=\"google_ads\"],.ad-banner,[class*=\"sponsored\"],.ad-slot-renderer,.ytm-companion-ad-renderer,.ytp-ad-overlay-container{display:none!important;}';" +
                "(document.head||document.documentElement).appendChild(s);" +
                "}catch(e){}})();",
                null
        );
        if (url != null && url.contains("search.brave.com")) {
            injectBraveCleanJs(view);
        }
    }

    @Override
    public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
        super.doUpdateVisitedHistory(view, url, isReload);
        if (url != null && (url.contains("youtube.com") || url.contains("youtu.be"))) {
            injectYouTubeJs(view);
        }
    }

    private MainActivity this_() {
        return MainActivity.this;
    }
    }

    private class VeilWebChromeClient extends WebChromeClient {

    @Override
    public void onPermissionRequest(PermissionRequest request) {
        if (request == null) return;
        pendingWebPermission = request;

        List<String> androidPerms = new ArrayList<>();
        for (String res : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) {
                androidPerms.add(Manifest.permission.CAMERA);
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res)) {
                androidPerms.add(Manifest.permission.RECORD_AUDIO);
            }
        }

        if (!androidPerms.isEmpty()) {
            boolean allGranted = true;
            for (String p : androidPerms) {
                if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                request.grant(request.getResources());
            } else {
                requestPermissions(androidPerms.toArray(new String[0]), PERM_REQUEST_CODE);
            }
        } else {
            request.grant(request.getResources());
        }
    }

    @Override
    public void onGeolocationPermissionsShowPrompt(String origin,
            GeolocationPermissions.Callback callback) {
        pendingGeoCallback = callback;
        pendingGeoOrigin = origin;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            callback.invoke(origin, true, false);
        } else {
            requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            }, PERM_REQUEST_CODE);
        }
    }

    @Override
    public void onShowCustomView(View view, CustomViewCallback callback) {
        if (customView != null) {
            callback.onCustomViewHidden();
            return;
        }
        customView = view;
        customViewCallback = callback;

        if (isExpanded || isTabSwitcherOpen) collapseBottomBar();
        if (orbContainer != null) orbContainer.setVisibility(View.GONE);
        webContainer.setVisibility(View.GONE);

        fullscreenContainer.removeAllViews();
        fullscreenContainer.addView(customView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        fullscreenContainer.setVisibility(View.VISIBLE);
        fullscreenContainer.bringToFront();

        String url = currentWebView != null ? currentWebView.getUrl() : "";
        if (url != null && (url.contains("youtube.com") || url.contains("youtu.be"))) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
    }

    @Override
    public void onHideCustomView() {
        if (customView == null) return;
        fullscreenContainer.setVisibility(View.GONE);
        ViewGroup parent = (ViewGroup) customView.getParent();
        if (parent != null) parent.removeView(customView);
        fullscreenContainer.removeAllViews();
        customView = null;

        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
            customViewCallback = null;
        }

        webContainer.setVisibility(View.VISIBLE);
        if (orbContainer != null && !isExpanded && !isTabSwitcherOpen) {
            orbContainer.setVisibility(View.VISIBLE);
            orbContainer.bringToFront();
        }
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }
    }

    private void injectBraveCleanJs(WebView view) {
        String js = "(function(){try{" +
                "const styleId='__veil_brave_clean';" +
                "if(!document.getElementById(styleId)){" +
                "const st=document.createElement('style');" +
                "st.id=styleId;" +
                "st.textContent='" +
                "[class*=\"promo\"],[class*=\"banner\"],[class*=\"upsell\"],[class*=\"download\"]," +
                "[id*=\"promo\"],[id*=\"banner\"],[data-testid*=\"promo\"],[data-testid*=\"banner\"]," +
                "header svg,header a[href*=\"brave.com\"] svg,header a[href*=\"brave.com\"] span," +
                ".logo,[class*=\"logo\"]{display:none!important;visibility:hidden!important;}" +
                "';" +
                "(document.head||document.documentElement).appendChild(st);" +
                "}" +
                "const sweep=()=>{" +
                "try{" +
                "document.querySelectorAll('a,button,div,span,p').forEach(el=>{" +
                "const t=(el.innerText||'').trim();" +
                "if(!t)return;" +
                "if(t.includes('Download Brave')||t.includes('Get Brave')||t.includes('Try Brave')||t.includes('ดาวน์โหลด Brave')){" +
                "const box=el.closest('[class*=\"banner\"],[class*=\"promo\"],[class*=\"card\"],[class*=\"modal\"],[class*=\"toast\"]')||el;" +
                "box.style.setProperty('display','none','important');" +
                "}" +
                "});" +
                "}catch(e){}" +
                "};" +
                "sweep();" +
                "if(!window.__veilBraveObs){" +
                "window.__veilBraveObs=new MutationObserver(sweep);" +
                "if(document.body||document.documentElement){" +
                "window.__veilBraveObs.observe(document.body||document.documentElement,{childList:true,subtree:true});" +
                "}" +
                "}" +
                "}catch(e){}})();";
        view.evaluateJavascript(js, null);
    }

    private void injectYouTubeJs(WebView view) {
        String js = "(function(){try{" +
                "const styleId='__veil_yt_style';" +
                "if(!document.getElementById(styleId)){" +
                "const st=document.createElement('style');" +
                "st.id=styleId;" +
                "st.textContent='" +
                ".ytp-ad-module,.ytp-ad-overlay-container,.ytp-ad-player-overlay,.ytp-ad-player-overlay-layout," +
                ".ytp-ad-image-overlay,.ytp-ad-text-overlay,.ytp-ad-action-interstitial,.ytp-ad-visit-advertiser-button," +
                ".ytp-ad-info-panel-container,.ytp-ad-button-icon,.ytp-ad-survey-question-renderer," +
                ".ytm-companion-ad-renderer,.ytm-promoted-sparkles-web-renderer,.ytm-promoted-video-renderer," +
                ".ytm-compact-promoted-item-renderer,.ytm-promoted-item-renderer," +
                "ytd-ad-slot-renderer,ytd-banner-promo-renderer,ytd-statement-renderer,ytd-in-feed-ad-layout-renderer," +
                "ytd-promoted-sparkles-web-renderer,ytd-promoted-video-renderer,ytd-display-ad-renderer," +
                "#masthead-ad,[class*=\"ad-slot\"],[class*=\"ytp-ad-\"],[data-ad-slot-id]{" +
                "display:none!important;visibility:hidden!important;opacity:0!important;pointer-events:none!important;" +
                "}" +
                ".ad-showing .ytp-scrim,.ad-interrupting .ytp-scrim," +
                ".ad-showing .ytp-cued-thumbnail-overlay,.ad-interrupting .ytp-cued-thumbnail-overlay," +
                ".ad-showing .ytp-iv-player-content,.ad-interrupting .ytp-iv-player-content{" +
                "display:none!important;opacity:0!important;" +
                "}" +
                ".ad-showing video,.ad-interrupting video," +
                "#movie_player.ad-showing video,#movie_player.ad-interrupting video," +
                ".html5-video-player.ad-showing video,.html5-video-player.ad-interrupting video{" +
                "filter:blur(22px) brightness(0.72)!important;" +
                "}" +
                "';" +
                "(document.head||document.documentElement).appendChild(st);" +
                "}" +
                "const isAdActive=()=>{" +
                "const player=document.querySelector('#movie_player,.html5-video-player');" +
                "return Boolean(document.querySelector('.ad-showing,.ad-interrupting'))" +
                "|| Boolean(player && player.classList && (player.classList.contains('ad-showing')||player.classList.contains('ad-interrupting')));" +
                "};" +
                "const hideBox=(el)=>{" +
                "if(!el)return;" +
                "if(el.querySelector('video,#movie_player,.html5-video-player'))return;" +
                "el.dataset.__veilHidden='1';" +
                "el.style.setProperty('display','none','important');" +
                "};" +
                "const hideChannelTopBanner=()=>{" +
                "try{" +
                "const all=document.querySelectorAll('ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,ytm-item-section-renderer,ytd-item-section-renderer,div,section');" +
                "all.forEach(el=>{" +
                "if(!el || el.dataset.__veilHidden==='1')return;" +
                "if(el.querySelector('video,#movie_player,.html5-video-player'))return;" +
                "const txt=(el.innerText||'').trim();" +
                "if(!txt || txt.length>260)return;" +
                "const lower=txt.toLowerCase();" +
                "const hasSponsored=lower.includes('sponsored')||lower.includes('visit site')||lower.includes('ได้รับการสนับสนุน');" +
                "const hasAdLink=Boolean(el.querySelector('a[href*=\"googleadservices.com\"],a[href*=\"doubleclick.net\"],[class*=\"promoted\"],[class*=\"ad-badge\"]'));" +
                "if(hasSponsored || hasAdLink){" +
                "let box=el;" +
                "let parent=el.parentElement;" +
                "for(let i=0;i<3 && parent;i++){" +
                "if(parent.querySelector('video,#movie_player,.html5-video-player'))break;" +
                "const pTxt=(parent.innerText||'').trim();" +
                "if(pTxt.length>0 && pTxt.length<=340){box=parent;}" +
                "parent=parent.parentElement;" +
                "}" +
                "hideBox(box);" +
                "}" +
                "});" +
                "}catch(e){}" +
                "};" +
                "if(!window.__veilAdClickGuard){" +
                "window.__veilAdClickGuard=true;" +
                "const blockAdClick=(e)=>{" +
                "if(!isAdActive())return;" +
                "const t=e.target;" +
                "const isSkip=t && t.closest && t.closest('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-overlay-close-button,[aria-label*=\"Skip\" i],[aria-label*=\"ข้าม\"]');" +
                "if(isSkip)return;" +
                "e.preventDefault();" +
                "e.stopPropagation();" +
                "setTimeout(()=>{try{const v=document.querySelector('video');if(v && isAdActive() && v.paused){v.play().catch(()=>{});}}catch(err){}},30);" +
                "};" +
                "window.addEventListener('click',blockAdClick,true);" +
                "}" +
                "if(window.__veilYtRunner)return;" +
                "let wasMuted=false;" +
                "let touchedAd=false;" +
                "let fastTicksLeft=0;" +
                "let timer=null;" +
                "let currentDelay=0;" +
                "const runStep=()=>{" +
                "try{" +
                "const video=document.querySelector('video');" +
                "const adShowing=isAdActive();" +
                "if(adShowing){fastTicksLeft=25;}" +
                "else if(touchedAd){fastTicksLeft=18;}" +
                "if(adShowing && video){" +
                "if(!touchedAd){wasMuted=video.muted;touchedAd=true;}" +
                "video.muted=true;" +
                "if(video.readyState>=2 && video.paused){try{video.play().catch(()=>{});}catch(e){}}" +
                "try{if(video.playbackRate!==16.0)video.playbackRate=16.0;}catch(e){}" +
                "const skip=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-overlay-close-button,[aria-label*=\"Skip\" i],[aria-label*=\"ข้าม\"]');" +
                "if(skip)skip.click();" +
                "}else if(video && touchedAd){" +
                "try{video.playbackRate=1.0;}catch(e){}" +
                "try{video.style.removeProperty('filter');}catch(e){}" +
                "video.muted=wasMuted;" +
                "if(video.readyState>=2 && video.paused){try{video.play().catch(()=>{});}catch(e){}}" +
                "touchedAd=false;" +
                "}" +
                "if(fastTicksLeft<=0 || !adShowing){" +
                "hideChannelTopBanner();" +
                "}" +
                "const nextDelay=(adShowing || fastTicksLeft>0)?80:1200;" +
                "if(fastTicksLeft>0)fastTicksLeft--;" +
                "if(nextDelay!==currentDelay){" +
                "if(timer)clearInterval(timer);" +
                "currentDelay=nextDelay;" +
                "timer=setInterval(runStep,currentDelay);" +
                "}" +
                "}catch(e){}" +
                "};" +
                "window.__veilYtRunner=runStep;" +
                "currentDelay=1200;" +
                "timer=setInterval(runStep,currentDelay);" +
                "runStep();" +
                "}catch(e){}})();";
        view.evaluateJavascript(js, null);
    }

    @Override
public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    if (requestCode != PERM_REQUEST_CODE) return;

    boolean granted = grantResults.length > 0
            && grantResults[0] == PackageManager.PERMISSION_GRANTED;

    if (pendingWebPermission != null) {
        if (granted) {
            pendingWebPermission.grant(pendingWebPermission.getResources());
        } else {
            pendingWebPermission.deny();
        }
        pendingWebPermission = null;
    }

    if (pendingGeoCallback != null) {
        pendingGeoCallback.invoke(pendingGeoOrigin, granted, false);
        pendingGeoCallback = null;
        pendingGeoOrigin = null;
    }
    }

    @Override
    protected void onPause() {
        setKeepScreenOn(false);
        super.onPause();
        if (orbBlob != null) orbBlob.stopSoftMotion();
        if (bottomWaveGlow != null) bottomWaveGlow.stopWaveMotion();
        if (currentWebView != null) currentWebView.resumeTimers();
    }

    @Override
    protected void onResume() {
        super.onResume();
        setKeepScreenOn(true);
        if (orbBlob != null) orbBlob.startSoftMotion();
        if ((isExpanded || isTabSwitcherOpen) && bottomWaveGlow != null) bottomWaveGlow.startWaveMotion();
        if (currentWebView != null) currentWebView.resumeTimers();
    }
}
