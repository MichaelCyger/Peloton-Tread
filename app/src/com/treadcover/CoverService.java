package com.treadcover;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Full-screen cover drawn over Just Run. It does not take focus, so the belt lock stays put. */
public final class CoverService extends Service implements TreadController.Listener {
    private static final String CHANNEL = "cover";
    private static final int NOTIFICATION_ID = 1;

    private WindowManager windows;
    private View overlay;
    private WindowManager.LayoutParams overlayParams;
    private View expandedBar;
    private View collapsedPill;
    private TextView pillMiles;
    private TextView speedView;
    private TextView inclineView;
    private TextView paceView;
    private TextView distanceView;
    private TextView timeView;
    private PauseGlyph pauseIcon;
    private View pauseButton;
    private View stopButton;
    private boolean workoutControlsOn;
    private boolean workoutControlsSet;
    private View modalScrim;
    private TreadController tread;
    private View pinPad;
    private TextView pinDots;
    private TextView pinError;
    private final StringBuilder pinEntry = new StringBuilder();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private static CoverService active;
    private static boolean metricsHidden;
    private static boolean beltMoving;
    /** Set on screen off so the next screen on (the monitor button) starts a fresh session. */
    private boolean monitorWasOff;
    private boolean screenReceiverRegistered;
    private boolean summaryShowing;
    private boolean collapsed;
    /** Minimized pill sits in the bottom-left corner instead of the bottom-right. Remembered. */
    private boolean pillLeft;
    private View pillMoveLeft;
    private View pillMoveRight;
    /** Quick buttons: PACE and INCLINE sections that fold like an accordion, one open at a time. */
    private LinearLayout quickRail;
    private WindowManager.LayoutParams railParams;
    private boolean railShown;
    private final QuickButton[] paceButtons = new QuickButton[PACE_MINUTES.length];
    private final QuickButton[] inclineButtons = new QuickButton[INCLINE_PERCENT.length];
    private SectionHeader paceHeader;
    private SectionHeader inclineHeader;
    private LinearLayout paceGroup;
    private LinearLayout inclineGroup;
    /** The unfolded section: SECTION_NONE, SECTION_PACE, or SECTION_INCLINE. Remembered. */
    private int openSection = SECTION_PACE;
    private static final String BELT_STATUS = "onepeloton.intent.action.BELT_STATUS";
    private static final String BELT_MOVING_EXTRA = "onepeloton.intent.extra.BELT_MOVING";

    /** Monitor power button. Screensaver does not turn the screen off, so it does not reset. */
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                monitorWasOff = true;
                if (tread != null) {
                    tread.screenOff();
                }
                return;
            }
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction()) && monitorWasOff) {
                monitorWasOff = false;
                finishWorkout();
                Log.i("CoverService", "metrics reset: monitor on");
                return;
            }
            if (BELT_STATUS.equals(intent.getAction())) {
                boolean moving = intent.getBooleanExtra(BELT_MOVING_EXTRA, true);
                // Logged so a step-off, the handle stop, and the safety key can be compared.
                Log.i("CoverService", "belt status moving=" + moving + " " + intent.getExtras());
                if (!moving) {
                    if (tread != null) {
                        tread.cancelRamp();
                    }
                    onPhysicalStop();
                }
            }
        }
    };

    /** True while the belt is actually moving, whether or not a show is playing. */
    public static boolean isBeltMoving() {
        return beltMoving;
    }

    /** Re-enable the belt controller. Does not change speed or incline. */
    public static void powerController() {
        CoverService service = active;
        if (service != null && service.tread != null) {
            service.tread.powerOn();
        }
    }

    /** Watch came to the front or left it. While the belt is stopped the quick buttons show only on Watch. */
    public static void onWatchFrontChanged() {
        CoverService service = active;
        if (service != null) {
            service.updateQuickRail();
        }
    }

    /** Hide the metrics bar while the Watch screensaver is up. */
    public static void setMetricsHidden(boolean hidden) {
        metricsHidden = hidden;
        CoverService service = active;
        if (service != null) {
            service.applyMetricsHidden();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        active = this;
        startForeground(NOTIFICATION_ID, notification());
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
        pillLeft = getSharedPreferences(TRAY_PREFS, MODE_PRIVATE).getBoolean(PREF_PILL_LEFT, false);
        openSection = getSharedPreferences(TRAY_PREFS, MODE_PRIVATE)
                .getInt(PREF_OPEN_SECTION, SECTION_PACE);
        if (openSection < SECTION_NONE || openSection > SECTION_INCLINE) {
            openSection = SECTION_PACE;
        }
        showCover();
        tread = new TreadController(this, this);
        tread.start();
        IntentFilter screen = new IntentFilter();
        screen.addAction(Intent.ACTION_SCREEN_OFF);
        screen.addAction(Intent.ACTION_SCREEN_ON);
        screen.addAction(BELT_STATUS);
        registerReceiver(screenReceiver, screen);
        screenReceiverRegistered = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (active == this) {
            active = null;
        }
        if (screenReceiverRegistered) {
            unregisterReceiver(screenReceiver);
            screenReceiverRegistered = false;
        }
        if (tread != null) {
            tread.stop();
        }
        dismissPinPad();
        dismissModal();
        if (quickRail != null) {
            windows.removeView(quickRail);
            quickRail = null;
        }
        if (overlay != null) {
            windows.removeView(overlay);
            overlay = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onTread(double speedMph, double inclinePercent, double miles, String elapsed) {
        handler.post(() -> render(speedMph, inclinePercent, miles, elapsed));
    }

    @Override
    public void onNeedPin() {
        handler.post(this::showPinPad);
    }

    private void render(double speed, double incline, double miles, String elapsed) {
        speedView.setText(String.format("%.1f", speed));
        inclineView.setText(String.format("%.1f%%", incline));
        if (speed > 0.05) {
            double minutes = 60.0 / speed;
            int whole = (int) minutes;
            int seconds = (int) Math.round((minutes - whole) * 60.0);
            if (seconds == 60) {
                whole += 1;
                seconds = 0;
            }
            paceView.setText(whole + ":" + (seconds < 10 ? "0" : "") + seconds);
        } else {
            paceView.setText("—");
        }
        distanceView.setText(String.format("%.2f", miles));
        timeView.setText(elapsed == null || elapsed.length() == 0 ? "0:00" : elapsed);
        pillMiles.setText(String.format("%.2f", miles));
        boolean moving = speed > 0.05;
        if (moving != beltMoving) {
            beltMoving = moving;
            if (moving) {
                HomeActivity.beltStarted();
            } else if (tread != null) {
                tread.cancelRamp();
            }
        }
        boolean clockRunning = elapsed != null && elapsed.length() > 0
                && (tread == null || !tread.isMetricsPaused());
        boolean paused = tread != null && tread.isMetricsPaused();
        setWorkoutControls(clockRunning || paused);
        updateQuickRail();
    }

    private static final int BAR_BG = Color.argb(236, 9, 11, 15);
    private static final int ACCENT = Color.rgb(96, 205, 170);
    private static final int ON_ACCENT = Color.rgb(8, 14, 12);
    private static final int LABEL = Color.rgb(150, 158, 168);
    private static final int HAIRLINE = Color.argb(38, 255, 255, 255);
    private static final int RAISED = Color.rgb(30, 35, 44);

    /**
     * Tray size against the first design. 0.8 takes a fifth off the bar's height, and off
     * every number, label, gap, and button in it, so the bar clears the last subtitle line
     * in Netflix. Pop-up dialogs are not part of the tray and keep their size.
     */
    private static final float TRAY_SCALE = 0.8f;
    /** Pace quick buttons in minutes per mile, fastest at the top. */
    private static final int[] PACE_MINUTES = {6, 7, 8, 9, 10, 11};
    /** Incline quick buttons in percent, steepest at the top (owner's choice, Dec 24 2026). */
    private static final int[] INCLINE_PERCENT = {10, 8, 6, 4, 2, 0};
    /** The quick-button column: 12dp from the left edge, 8dp of panel either side of 80dp buttons. */
    private static final int RAIL_LEFT_DP = 12;
    private static final int RAIL_PAD_DP = 8;
    private static final int QUICK_BUTTON_DP = 80;
    /** Right edge of the quick-button column, in dp from the left of the screen. Watch starts its tiles past it. */
    static final int RAIL_RIGHT_DP = RAIL_LEFT_DP + RAIL_PAD_DP + QUICK_BUTTON_DP + RAIL_PAD_DP;
    private static final int SECTION_NONE = 0;
    private static final int SECTION_PACE = 1;
    private static final int SECTION_INCLINE = 2;
    private static final String TRAY_PREFS = "tray";
    private static final String PREF_PILL_LEFT = "pill_left";
    private static final String PREF_OPEN_SECTION = "quick_open";

    private void showCover() {
        FrameLayout root = new FrameLayout(this);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(BAR_BG);

        View accent = new View(this);
        accent.setBackgroundColor(ACCENT);
        bar.addView(accent, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(2)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(tdp(28), tdp(12), tdp(16), tdp(12));

        inclineView = metric("0.0%", tsp(30));
        row.addView(metricColumn("INCLINE", inclineView), weight(1f));

        row.addView(divider());
        paceView = metric("—", tsp(30));
        row.addView(metricColumn("PACE", paceView), weight(1f));

        row.addView(divider());
        timeView = metric("0:00", tsp(30));
        row.addView(metricColumn("TIME", timeView), weight(1f));

        row.addView(divider());
        distanceView = metric("0.00", tsp(30));
        row.addView(metricColumn("MILES", distanceView), weight(1f));

        row.addView(divider());
        speedView = metric("0.0", tsp(30));
        row.addView(metricColumn("MPH", speedView), weight(1f));

        pauseIcon = new PauseGlyph(this);
        pauseButton = symbolButton(pauseIcon, v -> onPauseClicked());
        stopButton = symbolButton(new StopGlyph(this), v -> showStopConfirm());
        row.addView(pauseButton);
        row.addView(stopButton);
        setWorkoutControls(false);
        row.addView(iconButton("\u25BC", true, v -> setCollapsed(true)));

        bar.addView(row);

        expandedBar = bar;
        root.addView(bar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        // Minimized pill: miles (tap to open the bar), plus an arrow on its inner edge that
        // sends it to the other bottom corner. Only the arrow toward the open side shows.
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBaselineAligned(false);
        pill.setBackgroundColor(BAR_BG);
        pill.setMinimumHeight(dp(48));
        pillMoveLeft = pillMoveZone(true);
        pill.addView(pillMoveLeft, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout pillBody = new LinearLayout(this);
        pillBody.setOrientation(LinearLayout.HORIZONTAL);
        pillBody.setGravity(Gravity.CENTER_VERTICAL);
        pillBody.setPadding(tdp(18), tdp(10), tdp(18), tdp(10));
        pillMiles = metric("0.00", tsp(24));
        pillBody.addView(pillMiles);
        TextView pillUnit = label("  MILES   \u25B2");
        pillUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, tsp(12));
        pillBody.addView(pillUnit);
        pillBody.setContentDescription("Show the stats bar");
        pillBody.setOnClickListener(v -> setCollapsed(false));
        pill.addView(pillBody, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        pillMoveRight = pillMoveZone(false);
        pill.addView(pillMoveRight, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        pill.setVisibility(View.GONE);
        collapsedPill = pill;
        FrameLayout.LayoutParams pillParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        pillParams.gravity = Gravity.BOTTOM | Gravity.END;
        root.addView(pill, pillParams);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM;
        windows.addView(root, params);
        overlay = root;
        overlayParams = params;
        applyPillSide();
        // Added after the bar and before any dialog, so dialogs always cover it.
        buildQuickRail(type);
        applyMetricsHidden();
    }

    private void applyMetricsHidden() {
        int vis = metricsHidden ? View.GONE : View.VISIBLE;
        if (overlay != null) {
            overlay.setVisibility(vis);
        }
        if (modalScrim != null) {
            modalScrim.setVisibility(vis);
        }
        if (pinPad != null) {
            pinPad.setVisibility(vis);
        }
        updateQuickRail();
    }

    /** Arrow zone on one edge of the minimized pill. Tapping it moves the pill across. */
    private LinearLayout pillMoveZone(boolean onLeftEdge) {
        LinearLayout zone = new LinearLayout(this);
        zone.setOrientation(LinearLayout.HORIZONTAL);
        zone.setGravity(Gravity.CENTER_VERTICAL);
        zone.setBaselineAligned(false);
        TextView arrow = new TextView(this);
        // U+FE0E keeps the triangle a text glyph, never an emoji.
        arrow.setText(onLeftEdge ? "\u25C0\uFE0E" : "\u25B6\uFE0E");
        // Same tone as the minimize chevron, and large enough to find at a glance mid-run.
        arrow.setTextColor(Color.rgb(170, 178, 188));
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, tsp(20));
        arrow.setGravity(Gravity.CENTER);
        arrow.setMinWidth(dp(48));
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
        View rule = new View(this);
        rule.setBackgroundColor(HAIRLINE);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(dp(1), tdp(28));
        if (onLeftEdge) {
            zone.addView(arrow, arrowLp);
            zone.addView(rule, ruleLp);
        } else {
            zone.addView(rule, ruleLp);
            zone.addView(arrow, arrowLp);
        }
        zone.setContentDescription(onLeftEdge
                ? "Move the stats pill to the left corner"
                : "Move the stats pill to the right corner");
        zone.setOnClickListener(v -> togglePillSide());
        zone.setOnTouchListener(PRESS_FEEDBACK);
        return zone;
    }

    /** Dim while a finger is down, like the pause and stop buttons. Leaves the click to the view. */
    private static final View.OnTouchListener PRESS_FEEDBACK = (v, event) -> {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            v.setAlpha(0.6f);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            v.setAlpha(1f);
        }
        return false;
    };

    private void togglePillSide() {
        pillLeft = !pillLeft;
        getSharedPreferences(TRAY_PREFS, MODE_PRIVATE).edit()
                .putBoolean(PREF_PILL_LEFT, pillLeft).apply();
        collapsedPill.animate().cancel();
        collapsedPill.animate().alpha(0f).setDuration(90).withEndAction(() -> {
            applyPillSide();
            collapsedPill.animate().alpha(1f).setDuration(140).start();
        }).start();
    }

    /** Arrow on the inner edge, pill in its corner, and the window follows while minimized. */
    private void applyPillSide() {
        int side = pillLeft ? Gravity.START : Gravity.END;
        pillMoveLeft.setVisibility(pillLeft ? View.GONE : View.VISIBLE);
        pillMoveRight.setVisibility(pillLeft ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) collapsedPill.getLayoutParams();
        lp.gravity = Gravity.BOTTOM | side;
        collapsedPill.setLayoutParams(lp);
        if (collapsed && overlay != null) {
            overlayParams.gravity = Gravity.BOTTOM | side;
            windows.updateViewLayout(overlay, overlayParams);
        }
    }

    /**
     * Quick buttons: a column on the left, just above the bar, in a window of its own so the
     * rest of the screen keeps its taps. PACE and INCLINE fold like an accordion: a tap on a
     * heading opens that section and folds the other, and a tap on the open heading folds it.
     * Shown only while the bar is open and the belt is moving. A pace tap eases the belt to
     * that pace (TreadController.rampToSpeed); an incline tap moves the deck there one knob
     * step at a time (TreadController.rampToIncline).
     */
    private void buildQuickRail(int type) {
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable panel = new GradientDrawable();
        panel.setColor(BAR_BG);
        panel.setCornerRadius(dp(16));
        rail.setBackground(panel);
        rail.setPadding(dp(RAIL_PAD_DP), dp(4), dp(RAIL_PAD_DP), dp(4));

        for (int i = 0; i < PACE_MINUTES.length; i++) {
            paceButtons[i] = paceButton(PACE_MINUTES[i]);
        }
        for (int i = 0; i < INCLINE_PERCENT.length; i++) {
            inclineButtons[i] = inclineButton(INCLINE_PERCENT[i]);
        }
        paceHeader = new SectionHeader("PACE", "Pace", SECTION_PACE);
        paceGroup = quickGroup(paceButtons);
        inclineHeader = new SectionHeader("INCLINE", "Incline", SECTION_INCLINE);
        inclineGroup = quickGroup(inclineButtons);

        rail.addView(paceHeader, new LinearLayout.LayoutParams(dp(QUICK_BUTTON_DP), dp(48)));
        rail.addView(paceGroup);
        View rule = new View(this);
        rule.setBackgroundColor(HAIRLINE);
        rail.addView(rule, new LinearLayout.LayoutParams(dp(64), dp(1)));
        rail.addView(inclineHeader, new LinearLayout.LayoutParams(dp(QUICK_BUTTON_DP), dp(48)));
        rail.addView(inclineGroup);
        applyOpenSection(false);
        rail.setVisibility(View.GONE);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM | Gravity.START;
        params.x = dp(RAIL_LEFT_DP);
        params.y = tdp(84) + dp(10);
        windows.addView(rail, params);
        quickRail = rail;
        railParams = params;

        // Sit 10dp above the open bar, whatever height it lays out at.
        expandedBar.addOnLayoutChangeListener((v, left, top, right, bottom, ol, ot, or, ob) -> {
            int y = (bottom - top) + dp(10);
            if (bottom - top > 0 && railParams.y != y) {
                railParams.y = y;
                handler.post(() -> {
                    if (quickRail != null) {
                        windows.updateViewLayout(quickRail, railParams);
                    }
                });
            }
        });
    }

    /**
     * Show the rail while the bar is open, the board is unlocked, the screensaver is off, and
     * no summary is up. While the belt is stopped it shows only on Watch, so it never sits on
     * a show's controls or a keyboard, and its buttons are greyed: a tap only reminds the
     * runner to start with the speed knob. A screen tap never starts the belt (AGENTS.md).
     */
    private void updateQuickRail() {
        if (quickRail == null) {
            return;
        }
        boolean show = !collapsed && !metricsHidden && !summaryShowing
                && tread != null && tread.isUnlocked()
                && (beltMoving || HomeActivity.isInFront());
        if (show) {
            refreshQuickButtons();
        }
        if (show == railShown) {
            return;
        }
        railShown = show;
        quickRail.animate().cancel();
        if (show) {
            quickRail.setAlpha(0f);
            quickRail.setVisibility(View.VISIBLE);
            quickRail.animate().alpha(1f).setDuration(160).start();
        } else {
            quickRail.animate().alpha(0f).setDuration(120).withEndAction(() -> {
                if (!railShown && quickRail != null) {
                    quickRail.setVisibility(View.GONE);
                }
            }).start();
        }
    }

    /** Six buttons stacked with a 6dp gap. Folding a section hides its group. */
    private LinearLayout quickGroup(QuickButton[] buttons) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(0, 0, 0, dp(8));
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(QUICK_BUTTON_DP), dp(48));
            if (i > 0) {
                lp.topMargin = dp(6);
            }
            group.addView(buttons[i], lp);
        }
        return group;
    }

    private QuickButton paceButton(int minutes) {
        int tenths = Math.round(600f / minutes);
        String speed = String.format("%.1f", tenths / 10.0);
        return new QuickButton(false, tenths, minutes + ":00", speed + " MPH",
                "Set pace " + minutes + " minutes per mile, " + speed + " miles per hour");
    }

    private QuickButton inclineButton(int percent) {
        return new QuickButton(true, percent * 10, percent + "%", null,
                "Set incline " + percent + " percent");
    }

    /** Accordion: open the tapped section and fold the other, or fold it if it was open. */
    private void onSectionPressed(int section) {
        if (!railShown) {
            return;
        }
        openSection = openSection == section ? SECTION_NONE : section;
        getSharedPreferences(TRAY_PREFS, MODE_PRIVATE).edit()
                .putInt(PREF_OPEN_SECTION, openSection).apply();
        applyOpenSection(true);
        refreshQuickButtons();
    }

    /** Folding only hides buttons. A preset already under way keeps going. */
    private void applyOpenSection(boolean animate) {
        paceHeader.setOpen(openSection == SECTION_PACE);
        inclineHeader.setOpen(openSection == SECTION_INCLINE);
        showGroup(paceGroup, openSection == SECTION_PACE, animate);
        showGroup(inclineGroup, openSection == SECTION_INCLINE, animate);
    }

    private static void showGroup(View group, boolean show, boolean animate) {
        group.animate().cancel();
        if (!show) {
            group.setVisibility(View.GONE);
            return;
        }
        boolean appearing = group.getVisibility() != View.VISIBLE;
        group.setVisibility(View.VISIBLE);
        if (animate && appearing) {
            group.setAlpha(0f);
            group.animate().alpha(1f).setDuration(150).start();
        } else {
            group.setAlpha(1f);
        }
    }

    /**
     * Outlined while the belt or deck is being moved toward a preset; filled once the target
     * is that preset, including a value reached with the knob. A folded heading turns teal
     * while its preset is still under way.
     */
    private void refreshQuickButtons() {
        if (tread == null || paceHeader == null) {
            return;
        }
        int paceEasing = tread.getRampTargetTenths();
        int inclineEasing = tread.getInclineRampTargetTenths();
        markButtons(paceButtons, paceEasing, tread.getTargetSpeedTenths(), beltMoving);
        markButtons(inclineButtons, inclineEasing, tread.getTargetInclineTenths(), beltMoving);
        paceHeader.setBusy(paceEasing >= 0);
        inclineHeader.setBusy(inclineEasing >= 0);
    }

    private static void markButtons(QuickButton[] buttons, int easingTo, int target, boolean live) {
        for (QuickButton button : buttons) {
            if (button == null) {
                continue;
            }
            button.setLive(live);
            if (easingTo >= 0) {
                button.setState(button.tenths == easingTo ? QuickButton.EASING : QuickButton.IDLE);
            } else {
                button.setState(button.tenths == target ? QuickButton.ACTIVE : QuickButton.IDLE);
            }
        }
    }

    private void onQuickPressed(QuickButton button) {
        if (!railShown || tread == null || modalScrim != null || summaryShowing) {
            return;
        }
        if (!beltMoving) {
            // Greyed: presets only work on a belt that is already moving.
            showRailHint("Start the belt with the speed knob, then tap "
                    + (button.incline ? "an incline." : "a pace."));
            return;
        }
        boolean started = button.incline
                ? tread.rampToIncline(button.tenths)
                : tread.rampToSpeed(button.tenths);
        if (started) {
            refreshQuickButtons();
        } else {
            Log.i("CoverService", (button.incline ? "incline" : "pace")
                    + " preset refused: belt not moving, locked, or stopping");
        }
    }

    private Toast railHint;

    /** A short note beside the quick buttons. */
    private void showRailHint(String text) {
        if (railHint != null) {
            railHint.cancel();
        }
        railHint = Toast.makeText(this, text, Toast.LENGTH_SHORT);
        railHint.setGravity(Gravity.START | Gravity.CENTER_VERTICAL, dp(RAIL_RIGHT_DP + 16), 0);
        railHint.show();
    }

    private LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w);
    }

    private View divider() {
        View line = new View(this);
        line.setBackgroundColor(HAIRLINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), tdp(40));
        lp.setMargins(tdp(4), 0, tdp(4), 0);
        line.setLayoutParams(lp);
        return line;
    }

    private LinearLayout metricColumn(String title, TextView value) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView lbl = label(title);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, tsp(12));
        col.addView(lbl);
        col.addView(value);
        return col;
    }

    /** Subtle minimize chevron. Pause and stop are separate filled buttons. */
    private Button iconButton(String text, boolean chevron, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(Color.rgb(170, 178, 188));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, tsp(chevron ? 16 : 13));
        button.setLetterSpacing(chevron ? 0f : 0.1f);
        button.setBackgroundColor(Color.TRANSPARENT);
        // The glyph shrinks with the tray; the tap target stays at least 48dp wide.
        button.setMinWidth(Math.max(dp(48), tdp(chevron ? 44 : 64)));
        button.setMinHeight(tdp(56));
        button.setPadding(tdp(8), 0, tdp(8), 0);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(tdp(2), 0, tdp(2), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
        expandedBar.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        collapsedPill.setVisibility(collapsed ? View.VISIBLE : View.GONE);
        overlayParams.width = collapsed
                ? WindowManager.LayoutParams.WRAP_CONTENT
                : WindowManager.LayoutParams.MATCH_PARENT;
        overlayParams.gravity = collapsed
                ? (Gravity.BOTTOM | (pillLeft ? Gravity.START : Gravity.END))
                : Gravity.BOTTOM;
        windows.updateViewLayout(overlay, overlayParams);
        updateQuickRail();
    }

    /** Filled, rounded control so pause and stop read as buttons, not labels. */
    private FrameLayout symbolButton(View icon, View.OnClickListener listener) {
        FrameLayout button = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(48, 56, 68));
        bg.setCornerRadius(tdp(14));
        button.setBackground(bg);
        button.setElevation(dp(3));
        button.addView(icon, new FrameLayout.LayoutParams(tdp(24), tdp(24), Gravity.CENTER));
        button.setOnClickListener(listener);
        button.setOnTouchListener((v, event) -> {
            if (!v.isEnabled()) {
                return true;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.setAlpha(0.6f);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.setAlpha(1f);
            }
            return false;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tdp(58), tdp(58));
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.setMargins(tdp(8), 0, 0, 0);
        button.setLayoutParams(lp);
        return button;
    }

    /** Pause and stop do nothing until the clock is running. A paused workout stays tappable so it can resume or end. */
    private void setWorkoutControls(boolean on) {
        if (pauseButton == null || stopButton == null) {
            return;
        }
        if (workoutControlsSet && workoutControlsOn == on) {
            return;
        }
        workoutControlsSet = true;
        workoutControlsOn = on;
        applyControl(pauseButton, on);
        applyControl(stopButton, on);
    }

    private void applyControl(View button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1f : 0.28f);
        button.setElevation(on ? dp(3) : 0);
    }

    private void onPauseClicked() {
        if (!workoutControlsOn || modalScrim != null) {
            return;
        }
        if (tread != null && tread.isMetricsPaused()) {
            tread.resumeMetrics();
            setPausedAppearance(false);
            return;
        }
        if (tread != null) {
            tread.pauseMetrics();
        }
        setPausedAppearance(true);
        pausePlayingVideo();
        showPauseModal();
    }

    /** Pause the show if one is playing. Does not resume it when the clock starts again. */
    private void pausePlayingVideo() {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audio == null) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(
                now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(
                now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        Log.i("CoverService", "media pause");
    }

    private void setPausedAppearance(boolean paused) {
        if (pauseIcon != null) {
            pauseIcon.setShowPlay(paused);
        }
    }

    private void showPauseModal() {
        LinearLayout scrim = modalScrim();
        LinearLayout card = modalCard();
        card.setMinimumWidth(dp(680));
        card.setPadding(dp(48), dp(40), dp(48), dp(32));

        PauseGlyph glyph = new PauseGlyph(this);
        LinearLayout.LayoutParams glyphLp = new LinearLayout.LayoutParams(dp(84), dp(84));
        glyphLp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(glyph, glyphLp);

        TextView message = new TextView(this);
        message.setText("Time and distance paused");
        message.setTextColor(Color.WHITE);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, dp(22), 0, dp(8));
        card.addView(message, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout note = new LinearLayout(this);
        note.setOrientation(LinearLayout.HORIZONTAL);
        note.setGravity(Gravity.CENTER_VERTICAL);
        note.addView(pauseNote("Belt runs, click "));
        PauseGlyph play = new PauseGlyph(this);
        play.setShowPlay(true);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        playLp.setMargins(dp(2), 0, dp(2), 0);
        note.addView(play, playLp);
        note.addView(pauseNote(" to resume"));
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        noteLp.gravity = Gravity.CENTER_HORIZONTAL;
        noteLp.bottomMargin = dp(28);
        card.addView(note, noteLp);

        Button ok = pillButton("OK", Color.rgb(44, 50, 60), Color.WHITE);
        ok.setOnClickListener(v -> dismissModal());
        card.addView(ok);

        scrim.addView(card, cardParams());
        presentModal(scrim);
    }

    private TextView pauseNote(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.rgb(150, 158, 168));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        view.setIncludeFontPadding(false);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private void showStopConfirm() {
        if (!workoutControlsOn || modalScrim != null) {
            return;
        }
        LinearLayout scrim = modalScrim();
        LinearLayout card = modalCard();
        card.setMinimumWidth(dp(560));
        card.setPadding(dp(44), dp(32), dp(44), dp(28));

        TextView title = new TextView(this);
        title.setText("Stop this workout?");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setGravity(Gravity.CENTER);
        card.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView sub = new TextView(this);
        sub.setText("The belt will slow to a stop.");
        sub.setTextColor(Color.rgb(150, 158, 168));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(24));
        card.addView(sub, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);

        Button cancel = pillButton("Cancel", Color.rgb(44, 50, 60), Color.WHITE);
        cancel.setOnClickListener(v -> dismissModal());
        buttons.addView(cancel);

        Button sure = pillButton("I'm sure", ACCENT, Color.rgb(8, 14, 12));
        sure.setOnClickListener(v -> confirmStop());
        buttons.addView(sure);

        card.addView(buttons);
        scrim.addView(card, cardParams());
        presentModal(scrim);
    }

    /** On-screen "I'm sure": ease the belt down and open the workout summary. */
    private void confirmStop() {
        String incline = inclineView.getText().toString();
        String mph = speedView.getText().toString();
        String pace = paceView.getText().toString();
        String time = timeView.getText().toString();
        String miles = distanceView.getText().toString();
        if (tread != null) {
            tread.pauseMetrics();
            tread.stopBelt();
        }
        showSummary(incline, mph, pace, time, miles);
    }

    /**
     * The tread stopped the belt itself: a step-off (person-present), the handle's stop
     * button, the safety key, or the speed knob turned down to 0. The controller already
     * brought the belt to 0. takeExternalStop() forgets the old speed target, so the next knob
     * click starts from 0, never from the speed before the stop.
     *
     * The workout keeps going: time and miles carry on until the on-screen stop. The
     * broadcast does not say which of those stops it was, and a step-off must not end the
     * workout (owner, Dec 24 2026). Ignored when this app is the one slowing the belt.
     */
    private void onPhysicalStop() {
        if (summaryShowing || !workoutControlsOn || tread == null || !tread.takeExternalStop()) {
            return;
        }
        Log.i("CoverService", "belt stopped by the tread: workout continues");
    }

    private void showSummary(String incline, String mph, String pace, String time, String miles) {
        LinearLayout scrim = modalScrim();
        LinearLayout card = modalCard();
        card.setMinimumWidth(dp(680));

        View accent = new View(this);
        accent.setBackgroundColor(ACCENT);
        card.addView(accent, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(3)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(40), dp(28), dp(40), dp(32));

        TextView heading = new TextView(this);
        heading.setText("WORKOUT");
        heading.setTextColor(Color.rgb(150, 158, 168));
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        heading.setLetterSpacing(0.28f);
        heading.setGravity(Gravity.CENTER_HORIZONTAL);
        heading.setPadding(0, 0, 0, dp(18));
        body.addView(heading);

        LinearLayout heroes = new LinearLayout(this);
        heroes.setOrientation(LinearLayout.HORIZONTAL);
        heroes.setGravity(Gravity.CENTER);
        heroes.addView(summaryFigure(miles, "MILES", 56), weight(1f));
        heroes.addView(summaryFigure(time, "TIME", 56), weight(1f));
        body.addView(heroes, new LinearLayout.LayoutParams(dp(600), LinearLayout.LayoutParams.WRAP_CONTENT));

        View rule = new View(this);
        rule.setBackgroundColor(Color.argb(40, 255, 255, 255));
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        ruleLp.setMargins(dp(8), dp(22), dp(8), dp(18));
        body.addView(rule, ruleLp);

        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.HORIZONTAL);
        details.setGravity(Gravity.CENTER);
        details.addView(summaryFigure(incline, "INCLINE", 28), weight(1f));
        details.addView(summaryFigure(mph, "MPH", 28), weight(1f));
        details.addView(summaryFigure(pace, "PACE", 28), weight(1f));
        body.addView(details, new LinearLayout.LayoutParams(dp(600), LinearLayout.LayoutParams.WRAP_CONTENT));

        Button close = pillButton("Close", ACCENT, Color.rgb(8, 14, 12));
        close.setMinWidth(dp(220));
        close.setOnClickListener(v -> finishWorkout());
        LinearLayout.LayoutParams closeLp = (LinearLayout.LayoutParams) close.getLayoutParams();
        closeLp.topMargin = dp(28);
        closeLp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(close);

        card.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        scrim.addView(card, cardParams());
        summaryShowing = true;
        presentModal(scrim);
        updateQuickRail();
    }

    private LinearLayout summaryFigure(String value, String title, int sp) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(8), 0, dp(8), 0);
        col.addView(metric(value, sp));
        TextView lbl = label(title);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lbl.setPadding(0, dp(6), 0, 0);
        col.addView(lbl);
        return col;
    }

    /** Zero miles and time, and drop pause or stop dialogs. Does not change speed or incline. */
    private void finishWorkout() {
        summaryShowing = false;
        if (tread != null) {
            tread.resetSession();
        }
        if (distanceView != null) {
            distanceView.setText("0.00");
        }
        if (timeView != null) {
            timeView.setText("0:00");
        }
        if (pillMiles != null) {
            pillMiles.setText("0.00");
        }
        setPausedAppearance(false);
        setWorkoutControls(false);
        dismissModal();
        updateQuickRail();
    }

    private LinearLayout modalScrim() {
        LinearLayout scrim = new LinearLayout(this);
        scrim.setOrientation(LinearLayout.VERTICAL);
        scrim.setGravity(Gravity.CENTER);
        scrim.setBackgroundColor(Color.argb(205, 0, 0, 0));
        return scrim;
    }

    private LinearLayout modalCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(16, 18, 24));
        bg.setCornerRadius(dp(22));
        card.setBackground(bg);
        card.setClipToOutline(true);
        return card;
    }

    private void presentModal(View scrim) {
        dismissModal();
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        windows.addView(scrim, params);
        modalScrim = scrim;
    }

    private void dismissModal() {
        if (modalScrim == null) {
            return;
        }
        try {
            windows.removeView(modalScrim);
        } catch (IllegalArgumentException ignored) {
        }
        modalScrim = null;
    }

    /** Centered, content-sized card (vertical LinearLayout would otherwise stretch it full width). */
    private LinearLayout.LayoutParams cardParams() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private Button pillButton(String text, int bg, int fg) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(fg);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        button.setBackgroundColor(bg);
        button.setMinWidth(dp(150));
        button.setMinHeight(dp(60));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(12), 0, dp(12), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private Button control(String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(Color.WHITE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        button.setAllCaps(false);
        button.setBackgroundColor(Color.rgb(44, 50, 60));
        button.setMinWidth(dp(56));
        button.setMinHeight(dp(56));
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private void showPinPad() {
        if (pinPad != null) {
            return;
        }
        pinEntry.setLength(0);

        LinearLayout scrim = new LinearLayout(this);
        scrim.setOrientation(LinearLayout.VERTICAL);
        scrim.setGravity(Gravity.CENTER);
        scrim.setBackgroundColor(Color.argb(205, 0, 0, 0));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackgroundColor(Color.rgb(18, 20, 26));
        card.setPadding(dp(36), dp(28), dp(36), dp(28));

        TextView title = new TextView(this);
        title.setText("Enter Tread Lock PIN");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setPadding(0, 0, 0, dp(6));
        card.addView(title);

        pinDots = new TextView(this);
        pinDots.setTextColor(Color.rgb(120, 200, 255));
        pinDots.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        pinDots.setMinHeight(dp(42));
        card.addView(pinDots);

        pinError = new TextView(this);
        pinError.setTextColor(Color.rgb(230, 90, 90));
        pinError.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        pinError.setMinHeight(dp(20));
        card.addView(pinError);

        int[][] rows = {{1, 2, 3}, {4, 5, 6}, {7, 8, 9}};
        for (int[] row : rows) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (int d : row) {
                r.addView(pinKey(String.valueOf(d), d));
            }
            card.addView(r);
        }
        LinearLayout lastRow = new LinearLayout(this);
        lastRow.setOrientation(LinearLayout.HORIZONTAL);
        lastRow.addView(pinAction("Clear", () -> {
            pinEntry.setLength(0);
            updateDots();
        }));
        lastRow.addView(pinKey("0", 0));
        lastRow.addView(pinAction("Cancel", this::dismissPinPad));
        card.addView(lastRow);

        scrim.addView(card, cardParams());

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        windows.addView(scrim, params);
        pinPad = scrim;
        updateDots();
    }

    private Button pinKey(String label, int digit) {
        Button button = control(label, v -> {
            if (pinEntry.length() < 8) {
                pinEntry.append(digit);
                updateDots();
            }
            if (pinEntry.length() == 4) {
                submitPin();
            }
        });
        button.setMinWidth(dp(76));
        button.setMinHeight(dp(64));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        return button;
    }

    private Button pinAction(String label, Runnable action) {
        Button button = control(label, v -> action.run());
        button.setMinWidth(dp(76));
        button.setMinHeight(dp(64));
        return button;
    }

    private void updateDots() {
        if (pinDots == null) {
            return;
        }
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < pinEntry.length(); i++) {
            dots.append("\u25CF ");
        }
        pinDots.setText(dots.toString().trim());
        if (pinError != null) {
            pinError.setText("");
        }
    }

    private void submitPin() {
        if (tread == null) {
            return;
        }
        int result = tread.tryUnlock(pinEntry.toString());
        if (result == 0) {
            dismissPinPad();
        } else {
            pinEntry.setLength(0);
            updateDots();
            pinError.setText("Incorrect PIN");
        }
    }

    private void dismissPinPad() {
        if (pinPad != null) {
            windows.removeView(pinPad);
            pinPad = null;
        }
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.rgb(150, 158, 168));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        view.setLetterSpacing(0.18f);
        return view;
    }

    private TextView metric(String text, float sp) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        return view;
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    /** A tray dimension: dp at TRAY_SCALE. */
    private int tdp(float value) {
        return dp(value * TRAY_SCALE);
    }

    /** A tray text size: sp at TRAY_SCALE. */
    private float tsp(float sp) {
        return sp * TRAY_SCALE;
    }

    /** One quick button: the preset on top and, for pace, the belt speed it maps to underneath. */
    private final class QuickButton extends LinearLayout {
        static final int IDLE = 0;
        static final int EASING = 1;
        static final int ACTIVE = 2;

        /** True for an incline preset, false for a pace preset. */
        final boolean incline;
        /** Belt speed in tenths of a mph (6:00 is 10.0), or incline in tenths of a percent. */
        final int tenths;
        private final String spoken;
        private final TextView main;
        private final TextView sub;
        private final GradientDrawable bg = new GradientDrawable();
        private int state = -1;
        private boolean live = true;

        QuickButton(boolean incline, int tenths, String mainText, String subText, String spoken) {
            super(CoverService.this);
            this.incline = incline;
            this.tenths = tenths;
            this.spoken = spoken;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            bg.setCornerRadius(dp(12));
            setBackground(bg);

            main = new TextView(CoverService.this);
            main.setText(mainText);
            main.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            main.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            main.setIncludeFontPadding(false);
            main.setGravity(Gravity.CENTER_HORIZONTAL);
            addView(main);

            if (subText != null) {
                sub = label(subText);
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, tsp(12));
                sub.setIncludeFontPadding(false);
                sub.setPadding(0, dp(3), 0, 0);
                addView(sub);
            } else {
                sub = null;
            }

            setContentDescription(spoken);
            setOnClickListener(v -> onQuickPressed(this));
            setOnTouchListener(PRESS_FEEDBACK);
            setState(IDLE);
        }

        void setState(int next) {
            if (next == state) {
                return;
            }
            state = next;
            int subColor = LABEL;
            if (next == ACTIVE) {
                bg.setColor(ACCENT);
                bg.setStroke(0, Color.TRANSPARENT);
                main.setTextColor(ON_ACCENT);
                subColor = Color.argb(190, 8, 14, 12);
            } else if (next == EASING) {
                bg.setColor(RAISED);
                bg.setStroke(dp(2), ACCENT);
                main.setTextColor(ACCENT);
            } else {
                bg.setColor(RAISED);
                bg.setStroke(0, Color.TRANSPARENT);
                main.setTextColor(Color.WHITE);
            }
            if (sub != null) {
                sub.setTextColor(subColor);
            }
        }

        /**
         * Greyed while the belt is stopped. Dims the text and fill, not the view itself,
         * because the press feedback sets the view's alpha.
         */
        void setLive(boolean next) {
            if (next == live) {
                return;
            }
            live = next;
            float alpha = next ? 1f : 0.38f;
            main.setAlpha(alpha);
            if (sub != null) {
                sub.setAlpha(alpha);
            }
            bg.setAlpha(Math.round(255 * alpha));
            setContentDescription(next ? spoken : spoken + ". Works once the belt is moving.");
        }
    }

    /**
     * A fold heading: the section name and a chevron that points the way the section will
     * move, down to open and up to fold. Teal while that section's preset is under way.
     */
    private final class SectionHeader extends LinearLayout {
        private final String spoken;
        private final TextView title;
        private final TextView chevron;
        private boolean open;
        private boolean busy;

        SectionHeader(String name, String spoken, int section) {
            super(CoverService.this);
            this.spoken = spoken;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER);

            title = label(name);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, tsp(14));
            title.setLetterSpacing(0.12f);
            title.setIncludeFontPadding(false);
            addView(title);

            chevron = new TextView(CoverService.this);
            // Full-size triangles, like the bar's own minimize chevron, so they read mid-run.
            chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, tsp(12));
            chevron.setIncludeFontPadding(false);
            chevron.setPadding(dp(6), 0, 0, 0);
            addView(chevron);

            setOnClickListener(v -> onSectionPressed(section));
            setOnTouchListener(PRESS_FEEDBACK);
            apply();
        }

        void setOpen(boolean next) {
            if (next != open) {
                open = next;
                apply();
            }
        }

        void setBusy(boolean next) {
            if (next != busy) {
                busy = next;
                apply();
            }
        }

        private void apply() {
            // U+FE0E keeps the triangles text glyphs, never emoji.
            chevron.setText(open ? "\u25B2\uFE0E" : "\u25BC\uFE0E");
            int color = busy ? ACCENT : (open ? Color.WHITE : LABEL);
            title.setTextColor(color);
            chevron.setTextColor(color);
            setContentDescription(spoken + " quick buttons, "
                    + (open ? "open. Tap to fold." : "folded. Tap to open."));
        }
    }

    private Notification notification() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Tread cover", NotificationManager.IMPORTANCE_LOW));
        }
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return builder
                .setContentTitle("Tread cover")
                .setContentText("Covering the Peloton screen")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .build();
    }

    /** Two bars, or a play triangle once time and distance are paused. */
    private static final class PauseGlyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean showPlay;

        PauseGlyph(Context context) {
            super(context);
            paint.setColor(Color.WHITE);
        }

        void setShowPlay(boolean showPlay) {
            this.showPlay = showPlay;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (showPlay) {
                Path path = new Path();
                float inset = w * 0.16f;
                path.moveTo(inset, h * 0.1f);
                path.lineTo(w - inset * 0.35f, h / 2f);
                path.lineTo(inset, h * 0.9f);
                path.close();
                canvas.drawPath(path, paint);
                return;
            }
            float barW = w * 0.28f;
            float gap = w * 0.16f;
            float left = (w - barW * 2f - gap) / 2f;
            float top = h * 0.06f;
            float bottom = h * 0.94f;
            float radius = barW / 4f;
            canvas.drawRoundRect(left, top, left + barW, bottom, radius, radius, paint);
            float second = left + barW + gap;
            canvas.drawRoundRect(second, top, second + barW, bottom, radius, radius, paint);
        }
    }

    /** Red octagon. The belt is not stopped; this ends the counted workout. */
    private static final class StopGlyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        StopGlyph(Context context) {
            super(context);
            paint.setColor(Color.rgb(214, 59, 59));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float rad = Math.min(getWidth(), getHeight()) / 2f;
            Path path = new Path();
            for (int i = 0; i < 8; i++) {
                double angle = Math.toRadians(-90 + 22.5 + i * 45.0);
                float x = cx + (float) (Math.cos(angle) * rad);
                float y = cy + (float) (Math.sin(angle) * rad);
                if (i == 0) {
                    path.moveTo(x, y);
                } else {
                    path.lineTo(x, y);
                }
            }
            path.close();
            canvas.drawPath(path, paint);
        }
    }
}
