package com.gacon.gcv2ray;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.RemoteViews;

import java.text.NumberFormat;
import java.util.Map;

/**
 * The "proxy is active" notification: shows the selected node and a "Turn off proxy" action.
 *
 * Non-root mode: it is the foreground notification of {@link MagicVpnService}.
 * Root mode: there is no service in the app, so it is a plain ongoing notification posted
 * whenever the app or the Quick Settings tile learns the proxy status (see {@link #showRoot}).
 */
final class ProxyNotifier {

    static final String CHANNEL = "mv_vpn";
    static final int NOTIF_ID = 1;
    static final String ACTION_STOP = "com.gacon.gcv2ray.STOP_PROXY";
    private static final String PREFS = "proxy_state";
    private static final int REQ_NOTIF = 3;
    private static final int MAX_NAME = 120;
    private static final double BYTES_PER_GB = 1024.0 * 1024 * 1024;
    private static final String K_TRAFFIC = "notif_traffic";
    private static final String K_NODE = "node";
    private static final String K_SUB_USED = "sub_used";
    private static final String K_SUB_TOTAL = "sub_total";
    private static final String K_SUB_MODE = "sub_nonroot";

    /** Root mode: the proxy is up and its notification is posted (the meter and repost() need it). */
    private static volatile boolean rootShown;

    private ProxyNotifier() {
    }

    // ------------------------------------------------------------ node name

    /** Store the node and its provider quota together for updates from the tile or traffic sampler. */
    static void setNode(Context c, String name, double used, double total) {
        String n = name == null ? "" : name.replaceAll("[\\r\\n]+", " ").trim();
        if (n.codePointCount(0, n.length()) > MAX_NAME) n = n.substring(0, n.offsetByCodePoints(0, MAX_NAME)) + "…";
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(K_NODE, n)
                .putLong(K_SUB_USED, n.isEmpty() ? -1 : byteCount(used))
                .putLong(K_SUB_TOTAL, byteCount(total))
                .putBoolean(K_SUB_MODE, RunMode.isNonRoot(c))
                .apply();
    }

    private static long byteCount(double value) {
        return Double.isFinite(value) && value >= 0 && value < Long.MAX_VALUE ? (long) value : -1;
    }

    // -------------------------------------------------- speed in the notification

    /** Opt-in (default off): show the tunnel's live speed and totals in the notification. */
    static boolean trafficEnabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(K_TRAFFIC, false);
    }

    static void setTrafficEnabled(Context c, boolean on) {
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_TRAFFIC, on).apply();
        syncTraffic(app);
        repost(app);                // drop / add the speed lines at once
    }

    /** Starts or stops the sampler to match: option on AND the proxy up (root or VpnService mode). */
    static void syncTraffic(Context c) {
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        boolean up;
        if (RunMode.isNonRoot(app)) {
            MagicVpnService s = VpnController.svc;
            up = s != null && s.engineUp();
        } else {
            up = rootShown;
        }
        if (up && trafficEnabled(app)) TrafficMeter.start(app);
        else TrafficMeter.stop();
    }

    /** Re-posts the notification with the latest numbers; no-op while the proxy is down. */
    static void repost(Context c) {
        try {
            if (RunMode.isNonRoot(c)) {
                MagicVpnService s = VpnController.svc;
                if (s != null) s.refreshTraffic();
            } else if (rootShown) {
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.notify(NOTIF_ID, build(c, false));
            }
        } catch (RuntimeException ignored) {    // notifications blocked
        }
    }

    // --------------------------------------------------------- notification

    static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, c.getString(R.string.vpn_channel), NotificationManager.IMPORTANCE_LOW));
        }
    }

    /** @param standby VPN up but the proxy idle on the unselected network (non-root "Apply proxy on") */
    static Notification build(Context c, boolean standby) {
        // An external session (magicv2ray://connect) shows "RUNNING - <name>" instead of the selected node.
        final String ext = ExternalSession.name(c);
        final boolean external = !ext.isEmpty();
        Map<String, ?> snapshot = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getAll();
        String node = (String) snapshot.get(K_NODE);
        String connection;
        if (external) {
            String from = ExternalSession.callerLabel(c);
            connection = from.isEmpty() ? c.getString(R.string.ext_notif_text) : c.getString(R.string.ext_notif_text_from, from);
        } else if (node == null || node.isEmpty()) {
            connection = c.getString(standby ? R.string.vpn_notif_paused : R.string.vpn_notif_text);
        } else {
            connection = c.getString(R.string.notif_node, node);
        }

        String summary = connection;
        String quota = "";
        if (!external && Boolean.valueOf(RunMode.isNonRoot(c)).equals(snapshot.get(K_SUB_MODE))
                && snapshot.get(K_SUB_USED) instanceof Long used && used >= 0) {
            NumberFormat formatter = NumberFormat.getNumberInstance(c.getResources().getConfiguration().getLocales().get(0));
            formatter.setMaximumFractionDigits(2);
            String usedGb = formatGb(formatter, used);
            String usedSize = c.getString(R.string.notif_gb, usedGb);
            String detail = snapshot.get(K_SUB_TOTAL) instanceof Long total && total > 0
                    ? c.getString(R.string.notif_gb_ratio, usedGb, formatGb(formatter, total))
                    : usedSize;
            summary = c.getString(R.string.notif_sub_used, usedSize);
            quota = c.getString(R.string.notif_sub_quota, detail);
        }

        int accent = c.getColor(R.color.mv_notif_accent);
        int speedColor = c.getColor(R.color.mv_notif_speed);
        SpannableStringBuilder compact = new SpannableStringBuilder();
        SpannableStringBuilder expanded = new SpannableStringBuilder();
        boolean showTraffic = Boolean.TRUE.equals(snapshot.get(K_TRAFFIC)) && TrafficMeter.running();
        String speed = showTraffic ? TrafficMeter.line() : "";
        if (!speed.isEmpty()) {
            appendHighlight(compact, speed, speedColor);
            compact.append(" · ");
            appendHighlight(expanded, c.getString(R.string.notif_speed, speed), speedColor);
            expanded.append('\n');
        }
        if (quota.isEmpty()) {
            compact.append(summary);
        } else {
            appendHighlight(compact, summary, accent);
            appendHighlight(expanded, quota, accent);
            expanded.append('\n');
        }
        expanded.append(connection);
        String paused = c.getString(R.string.vpn_notif_paused);
        if (standby && !connection.equals(paused)) expanded.append('\n').append(paused);
        if (!speed.isEmpty()) {
            String totals = TrafficMeter.totals();
            if (!totals.isEmpty()) expanded.append('\n').append(c.getString(R.string.notif_session, totals));
        }

        PendingIntent open = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getBroadcast(c, 1,
                new Intent(c, StopProxyReceiver.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL)
                : new Notification.Builder(c);
        final String title = external ? c.getString(R.string.ext_notif_title, ext)
                : c.getString(standby ? R.string.notif_title_paused : R.string.notif_title_on);
        CharSequence fallback = new SpannableStringBuilder(compact).append('\n')
                .append(c.getText(R.string.notif_copyright));
        return nb.setContentTitle(title)
                .setContentText(fallback)
                .setCustomContentView(notificationView(c, title, compact, false))
                .setCustomBigContentView(notificationView(c, title, expanded, true))
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setColor(accent)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(c, R.drawable.ic_tile),
                        c.getString(external ? R.string.ext_notif_stop : R.string.notif_stop), stop).build())
                .setCategory(Notification.CATEGORY_SERVICE)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
    }

    private static void appendHighlight(SpannableStringBuilder line, String text, int color) {
        int start = line.length();
        line.append(text, new ForegroundColorSpan(color), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        line.setSpan(new StyleSpan(Typeface.BOLD), start, line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static RemoteViews notificationView(Context c, String title, CharSequence text, boolean expanded) {
        RemoteViews view = new RemoteViews(c.getPackageName(), R.layout.notification_proxy);
        view.setTextViewText(R.id.proxy_notif_title, title);
        view.setTextColor(R.id.proxy_notif_title, c.getColor(R.color.mv_notif_accent));
        if (expanded) {
            view.setViewVisibility(R.id.proxy_notif_summary, View.GONE);
            view.setViewVisibility(R.id.proxy_notif_details, View.VISIBLE);
            view.setTextViewText(R.id.proxy_notif_details, text);
        } else {
            view.setTextViewText(R.id.proxy_notif_summary, text);
        }
        return view;
    }

    private static String formatGb(NumberFormat formatter, long bytes) {
        double gb = bytes / BYTES_PER_GB;
        if (gb > 0 && gb < 0.01) return "<" + formatter.format(0.01);
        return formatter.format(gb);
    }

    /** Root mode: post the notification while the proxy runs, remove it otherwise. */
    static void showRoot(Context c, boolean running) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        OomGuard.start(c);          // root mode: keep this process (and its notification) alive
        ExternalApi.observe(c, running, running ? null : ExternalApi.REASON_STOPPED);
        rootShown = running;
        syncTraffic(c);
        try {
            if (running) {
                ensureChannel(c);
                nm.notify(NOTIF_ID, build(c, false));
            } else {
                nm.cancel(NOTIF_ID);
            }
        } catch (RuntimeException ignored) {    // notifications blocked: nothing to show
        }
    }

    /**
     * Tells a live WebUI that the engine was started or stopped behind its back (Quick Settings tile, notification
     * button) so it re-reads the status. The second ping covers the non-root teardown, which can still be finishing
     * when stop() returns.
     */
    static void syncUi(Context c) {
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        ExternalSession.pingUi(app);
        new Handler(Looper.getMainLooper()).postDelayed(() -> ExternalSession.pingUi(app), 1000);
    }

    /**
     * The "Turn off proxy" button. While an external session runs it ends that session instead,
     * which puts the previously selected node back; blocks, call it from a worker thread.
     */
    static void stopProxy(Context c) {
        if (ExternalSession.isActive(c)) {
            ExternalSession.end(c);
            return;
        }
        stopEngine(c);
    }

    /** Stops the engine for real, whatever is selected; blocks, call it from a worker thread. */
    static void stopEngine(Context c) {
        if (RunMode.isNonRoot(c)) {
            VpnController.stop();           // the service removes its own notification
            return;
        }
        RootShell.init(c);
        RootShell.run(RootShell.sq(ModuleInstaller.HELPER) + " proxy_control stop 2>&1", 30_000);
        showRoot(c, false);
    }

    /**
     * Android 13+: asks once for the notification permission.
     * @return true when the dialog was shown (the answer arrives in onRequestPermissionsResult)
     */
    static boolean askPermissionOnce(Activity a) {
        if (Build.VERSION.SDK_INT < 33) return false;
        if (a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false;
        SharedPreferences p = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean("asked_notif", false)) return false;
        p.edit().putBoolean("asked_notif", true).apply();
        a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        return true;
    }
}
