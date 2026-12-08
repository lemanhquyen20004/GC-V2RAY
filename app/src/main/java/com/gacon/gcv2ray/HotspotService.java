package com.gacon.gcv2ray;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Privileged half of "Share proxy via Shizuku". Runs in a Shizuku UserService, i.e. as the shell
 * user (UID 2000), in its own process; the app never calls anything in here directly, only through
 * {@link IHotspotService}. It must not touch any other class of this app: it is created by
 * app_process with nothing but the APK on its class path, no Application, no resources.
 *
 * The technique is the one the Shizzi project (github.com/carlelieser/shizzi) proved out:
 *
 *   1. TestNetworkManager creates a TUN and registers it as a "test network".
 *   2. TetheringManager.setPreferTestNetworks(true) makes the tethering stack pick that network
 *      as the hotspot / USB upstream (this is the load-bearing call, API 33+ or a new enough
 *      tethering module).
 *   3. TetheringManager.startTethering() brings up the downstream.
 *
 * Shell may do all of that (MANAGE_TEST_NETWORKS, TETHER_PRIVILEGED) but may not configure
 * routing itself, so the packets that arrive on the TUN need a userspace TCP/IP stack.
 * Shizzi ships a Go/gVisor one; GC V2Ray already carries one, Xray's own `tun` inbound, so
 * this class only hands the TUN fd to the app (getTunFd) and the app feeds it to a small xray
 * "bridge" process that forwards into the main engine.
 *
 * Fail-closed is the main design rule: if tethering ever reports an upstream other than the TUN,
 * hotspot clients would reach the internet directly and bypass the proxy, so the session is
 * ended (see {@link #watchdogLoop}) rather than tolerated.
 */
public final class HotspotService extends IHotspotService.Stub {

    /** Bump together with the AIDL: the app refuses a service process built from other code. */
    static final int CONTRACT_VERSION = 4;

    private static final String TAG = "MagicHotspot";
    private static final String SHELL_PACKAGE = "com.android.shell";

    // Documentation ranges (RFC 5737 / 3849): they cannot collide with a real network, and they are
    // unrelated to the 198.18.0.1/16 the non-root VpnService uses.
    private static final String TUN_ADDRESS = "192.0.2.2";
    private static final int TUN_PREFIX = 24;
    private static final String TUN_ADDRESS_V6 = "2001:db8::2";
    private static final int TUN_PREFIX_V6 = 64;
    /** Keep in sync with the "mtu" of the bridge's tun inbound (NonRootEnv.hotspotConfig). */
    static final int TUN_MTU = 1500;
    // Tethering clients take their DNS from the upstream network; hijacked by Xray if enabled.
    private static final String[] TUN_DNS = {"1.1.1.1", "2606:4700:4700::1111"};

    static final int TETHERING_WIFI = 0;
    static final int TETHERING_USB = 1;

    private static final long AVAILABILITY_TIMEOUT_MS = 10_000;
    private static final long DOWNSTREAM_SETTLE_MS = 10_000;
    private static final long UPSTREAM_SETTLE_MS = 8_000;
    private static final long UPSTREAM_RELEASE_MS = 4_000;
    private static final long STOP_SETTLE_MS = 3_000;
    private static final long START_TIMEOUT_MS = 15_000;
    private static final long WATCHDOG_INTERVAL_MS = 5_000;
    private static final int DOWNSTREAM_STOP_ATTEMPTS = 3;
    private static final int LOG_LINES = 60;

    /** An upstream drifting to another interface leaks, so it is fatal after very few strikes. */
    private static final int DRIFT_STRIKES = 2;
    /** An absent upstream forwards nothing (nothing leaks), so it is tolerated much longer. */
    private static final int ABSENT_STRIKES = 12;

    private enum State { IDLE, PREPARED, STARTING, ACTIVE, ERROR }

    private final Context baseContext;
    private Context shellContext;

    private final Object lock = new Object();
    private final Binder testNetworkLifetime = new Binder();
    private final Deque<String> log = new ArrayDeque<>();
    private final Set<Integer> started = new LinkedHashSet<>();

    private State state = State.IDLE;
    private String detail = "not started";
    private boolean wantWifi = true;
    private boolean wantUsb = false;
    private int maxClients;
    private boolean useRootRouting;
    private RootHotspotRouting rootRouting;
    private long[] rootCounterBaseline;

    private Object tunInterface;               // android.net.TestNetworkInterface
    private ParcelFileDescriptor tunFd;
    private String interfaceName;
    private Network testNetwork;
    private ConnectivityManager.NetworkCallback keepAlive;
    private boolean preferSet;
    private long activeSince;

    private IBinder clientLifetime;
    private IBinder.DeathRecipient clientDeath;
    private Thread shutdownHook;
    private volatile Thread watchdog;

    private volatile int clientCount;
    private volatile JSONObject clientNames = new JSONObject();
    private long clientCountAt;

    @SuppressWarnings("unused")             // Shizuku instantiates this one
    public HotspotService() {
        this(acquireSystemContext());
    }

    @SuppressWarnings("unused")             // Shizuku v13+ tries this one first
    public HotspotService(Context context) {
        this.baseContext = context;
    }

    // ------------------------------------------------------------------ AIDL

    @Override
    public String wifiConfiguration(String changes) {
        try {
            return HotspotConfiguration.access(shell(), changes);
        } catch (RuntimeException ignored) {
            return "{\"ok\":false,\"reason\":\"unsupported\"}";
        }
    }

    @Override
    public int getContractVersion() {
        return CONTRACT_VERSION;
    }

    @Override
    public String checkCompatibility() {
        JSONObject o = new JSONObject();
        try {
            String code = "ok";
            if (Build.VERSION.SDK_INT < 30) {
                code = "sdk";
            } else if (!contextUsable(o)) {
                code = "context";
            } else if (!testNetworkAvailable()) {
                code = "no_test_network";
            } else if (!preferTestNetworksAvailable()) {
                code = "no_prefer";     // API 30-32 without a new enough tethering module
            }
            o.put("ok", "ok".equals(code));
            o.put("code", code);
            o.put("sdk", Build.VERSION.SDK_INT);
            o.put("uid", android.os.Process.myUid());
        } catch (JSONException ignored) {
        }
        return o.toString();
    }

    @Override
    public String prepare(String options, IBinder lifetime) {
        synchronized (lock) {
            if ((state != State.IDLE && state != State.ERROR) || rootRouting != null) {
                return statusLocked();
            }
            parseOptions(options);
            state = State.STARTING;
            detail = "creating the test network";
            started.clear();
            note("prepare: wifi=" + wantWifi + " usb=" + wantUsb + ", sdk " + Build.VERSION.SDK_INT
                    + ", " + Build.MANUFACTURER + " " + Build.MODEL);
            try {
                watchClient(lifetime);
                installShutdownHook();
                if (useRootRouting) {
                    if (android.os.Process.myUid() != 0 || clientLifetime == null) {
                        throw new IOException("the root helper or its lifetime Binder is unavailable");
                    }
                    if (!reportedDownstreams().isEmpty()) {
                        throw new IOException("turn off existing Android tethering before starting kernel routing");
                    }
                    rootRouting = new RootHotspotRouting();
                    rootRouting.prepare();
                    interfaceName = RootHotspotRouting.TUN;
                } else {
                    JSONObject compat = new JSONObject(checkCompatibility());
                    if (!compat.optBoolean("ok")) {
                        throw new IllegalStateException("not supported on this device: " + compat.optString("code"));
                    }
                    bringUpTun();
                }
                state = State.PREPARED;
                detail = "tun up: " + interfaceName;
                note(detail + " (mtu " + TUN_MTU + ")");
            } catch (Throwable t) {
                fail("prepare", t);
            }
            return statusLocked();
        }
    }

    @Override
    public ParcelFileDescriptor getTunFd() {
        synchronized (lock) {
            if (tunFd == null || state == State.IDLE || state == State.ERROR) {
                throw new IllegalStateException("no TUN: prepare() has not succeeded");
            }
            try {
                return ParcelFileDescriptor.dup(tunFd.getFileDescriptor());
            } catch (IOException e) {
                throw new IllegalStateException("cannot duplicate the TUN fd: " + e.getMessage());
            }
        }
    }

    @Override
    public String activate() {
        synchronized (lock) {
            if (state != State.PREPARED) {
                return statusLocked();
            }
            state = State.STARTING;
            detail = "starting the downstream";
            try {
                if (rootRouting == null) {
                    // A stale flag from a killed session would make the next one fail in odd ways.
                    try {
                        setPreferTestNetworks(false);
                    } catch (Throwable t) {
                        note("could not clear the stale test-network preference: " + rootMessage(t));
                    }
                    setPreferTestNetworks(true);
                    preferSet = true;
                    note("tethering now prefers test networks");
                }

                restartDownstream();
                if (rootRouting != null) {
                    rootRouting.attach(rootDownstreams());
                    rootCounterBaseline = rootClientCounters();
                    note("root kernel routes verified for " + interfaceName);
                } else {
                    verifyUpstream(interfaceName);
                    note("upstream verified: " + interfaceName + " is the sole upstream");
                }

                state = State.ACTIVE;
                activeSince = System.currentTimeMillis();
                detail = "hotspot clients route through " + interfaceName;
                startWatchdog();
            } catch (Throwable t) {
                fail("activate", t);
            }
            return statusLocked();
        }
    }

    @Override
    public String stop() {
        synchronized (lock) {
            note("stop requested");
            String problem = teardownLocked();
            if (problem == null) {
                state = State.IDLE;
                detail = "stopped";
            } else {
                state = State.ERROR;
                detail = problem;
            }
            return statusLocked();
        }
    }

    @Override
    public String getStatus() {
        synchronized (lock) {
            return statusLocked();
        }
    }

    /**
     * app_process mode (HotspotMain): hands this Binder to the app with an explicit broadcast sent
     * as the shell user. Shizuku does this job itself in the other mode.
     */
    void sendBinderToApp(String packageName, String nonce) {
        android.content.Intent i = new android.content.Intent(HotspotMain.ACTION);
        i.setComponent(new android.content.ComponentName(packageName, packageName + ".HotspotBinderReceiver"));
        android.os.Bundle b = new android.os.Bundle();
        b.putBinder(HotspotMain.KEY_BINDER, this);
        i.putExtra(HotspotMain.EXTRA_BUNDLE, b);
        i.putExtra(HotspotMain.EXTRA_NONCE, nonce);
        i.addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND
                | android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        // 1st choice: a synchronous ContentProvider call (what Shizuku does); it reports its failures.
        try {
            if (callProvider(packageName, nonce)) {
                System.err.println("binder delivered via content provider");
                return;
            }
            System.err.println("content provider did not accept the binder");
        } catch (Throwable t) {
            System.err.println("content provider hand-over failed: " + rootMessage(t));
        }
        // A bare app_process has no ApplicationThread registered with ActivityManager, so
        // Context.sendBroadcast() is rejected ("Unable to find app for caller") or dropped. Go to
        // IActivityManager directly with a null caller, exactly like `am broadcast` does as shell.
        try {
            Object rc = broadcastAsShell(i);
            System.err.println("binder broadcast sent via IActivityManager, result " + rc);
            return;
        } catch (Throwable t) {
            System.err.println("IActivityManager broadcast failed: " + rootMessage(t));
        }
        shell().sendBroadcast(i);
        System.err.println("binder broadcast sent via Context");
    }

    private static Object broadcastAsShell(android.content.Intent intent) throws Exception {
        IBinder amBinder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "activity");
        if (amBinder == null) throw new IllegalStateException("the activity service is unavailable");
        Class<?> amClass = Class.forName("android.app.IActivityManager");
        Object am = Class.forName("android.app.IActivityManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, amBinder);

        Method target = null;
        for (Method m : amClass.getMethods()) {
            if (m.getName().equals("broadcastIntentWithFeature")) {
                target = m;
                break;
            }
        }
        if (target == null) throw new NoSuchMethodException("broadcastIntentWithFeature");

        // Signatures differ per release (12: 14 args, 13: 15, 14+: 16) but share this shape:
        // (caller, feature, Intent, type, resultTo, int code, String data, Bundle map,
        //  String[]..., int appOp, Bundle options, boolean serialized, boolean sticky, int userId)
        Class<?>[] types = target.getParameterTypes();
        int ints = 0;
        for (Class<?> t : types) if (t == int.class) ints++;
        Object[] args = new Object[types.length];
        int intIdx = 0;
        for (int k = 0; k < types.length; k++) {
            Class<?> t = types[k];
            if (t == android.content.Intent.class) {
                args[k] = intent;
            } else if (t == int.class) {
                args[k] = (intIdx == ints - 1) ? Integer.valueOf(-2)      // USER_CURRENT
                        : (intIdx == 0 ? Integer.valueOf(0) : Integer.valueOf(-1)); // code, OP_NONE
                intIdx++;
            } else if (t == boolean.class) {
                args[k] = Boolean.FALSE;
            } else {
                args[k] = null;
            }
        }
        return target.invoke(am, args);
    }

    /**
     * IContentProvider.call differs per release and per ROM. Known AOSP shapes:
     * 10: (pkg, method, arg, extras); 11: (pkg, tag, method, arg, extras) or with authority;
     * 12-13: (pkg, tag, authority, method, arg, extras); 14+: (AttributionSource, authority, method, arg, extras).
     * Because MIUI/HyperOS may differ, the signature is logged and every plausible placement of the
     * authority is tried until the provider reports "accepted" (a wrong placement only costs a SecurityException).
     */
    private static Object invokeProviderCall(Object provider, String authority, android.os.Bundle extras)
            throws Exception {
        // IContentProvider has several "call" overloads. Since Android 12 a deprecated default
        // overload (pkg, method, arg, extras) is kept that forwards with authority "unknown", which the
        // provider rejects. Pick the real one: AttributionSource variant first, else most parameters.
        Method call = null;
        for (Method m : Class.forName("android.content.IContentProvider").getMethods()) {
            if (!m.getName().equals("call")) continue;
            boolean mAttr = false;
            for (Class<?> c : m.getParameterTypes()) {
                if (c.getName().equals("android.content.AttributionSource")) mAttr = true;
            }
            boolean bestAttr = false;
            if (call != null) {
                for (Class<?> c : call.getParameterTypes()) {
                    if (c.getName().equals("android.content.AttributionSource")) bestAttr = true;
                }
            }
            if (call == null
                    || (mAttr && !bestAttr)
                    || (mAttr == bestAttr && m.getParameterTypes().length > call.getParameterTypes().length)) {
                call = m;
            }
        }
        if (call == null) throw new NoSuchMethodException("IContentProvider.call");
        Class<?>[] t = call.getParameterTypes();
        System.err.println("IContentProvider.call = " + call.toGenericString()
                + " sdk=" + android.os.Build.VERSION.SDK_INT
                + " release=" + android.os.Build.VERSION.RELEASE);

        int stringCount = 0;
        boolean hasAttr = false;
        for (Class<?> c : t) {
            if (c == String.class) stringCount++;
            else if (c.getName().equals("android.content.AttributionSource")) hasAttr = true;
        }
        if (stringCount < 2) throw new NoSuchMethodException("unsupported IContentProvider.call: " + call);

        // Candidate authority slot among the strings (method and arg are always the last two).
        // Start with the AOSP guess (just before method), then try the others.
        java.util.ArrayList<Integer> authSlots = new java.util.ArrayList<>();
        if (stringCount >= 3) {
            authSlots.add(stringCount - 3);
            for (int i = 0; i < stringCount - 2; i++) if (!authSlots.contains(i)) authSlots.add(i);
        }
        authSlots.add(-1);   // layout without any authority (Android 10 and older)

        Throwable last = null;
        for (int authSlot : authSlots) {
            Object[] a = new Object[t.length];
            int si = 0;
            for (int k = 0; k < t.length; k++) {
                Class<?> c = t[k];
                if (c == String.class) {
                    String v;
                    if (si == stringCount - 1) v = null;                              // arg
                    else if (si == stringCount - 2) v = HotspotMain.METHOD_SEND_BINDER; // method
                    else if (si == authSlot) v = authority;
                    else if (si == 0 && !hasAttr) v = callerPackage();              // callingPkg
                    else v = null;                                                   // attributionTag / spare
                    a[k] = v;
                    si++;
                } else if (c == android.os.Bundle.class) {
                    a[k] = extras;
                } else if (c.getName().equals("android.content.AttributionSource")) {
                    Class<?> bc = Class.forName("android.content.AttributionSource$Builder");
                    Object b = bc.getConstructor(int.class).newInstance(android.os.Process.myUid());
                    bc.getMethod("setPackageName", String.class).invoke(b, callerPackage());
                    a[k] = bc.getMethod("build").invoke(b);
                }
            }
            StringBuilder desc = new StringBuilder();
            for (Object o : a) {
                if (o instanceof String || o == null) desc.append(o).append(", ");
                else desc.append(o.getClass().getSimpleName()).append(", ");
            }
            try {
                Object reply = call.invoke(provider, a);
                boolean ok = reply instanceof android.os.Bundle && ((android.os.Bundle) reply).getBoolean("accepted");
                System.err.println("provider call authSlot=" + authSlot + " [" + desc + "] -> "
                        + (ok ? "accepted" : "not accepted (" + reply + ")"));
                if (ok) return reply;
            } catch (Throwable e) {
                last = e;
                System.err.println("provider call authSlot=" + authSlot + " [" + desc + "] failed: " + rootMessage(e));
            }
        }
        if (last instanceof Exception) throw (Exception) last;
        if (last != null) throw new RuntimeException(last);
        return null;
    }

    /** Calls HotspotBinderProvider as the shell user (getContentProviderExternal + IContentProvider.call). */
    private boolean callProvider(String pkg, String nonce) throws Exception {
        final String authority = pkg + HotspotMain.AUTHORITY_SUFFIX;
        IBinder amBinder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "activity");
        if (amBinder == null) throw new IllegalStateException("the activity service is unavailable");
        Class<?> amClass = Class.forName("android.app.IActivityManager");
        Object am = Class.forName("android.app.IActivityManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, amBinder);

        int userId = 0;
        try {
            userId = (Integer) Class.forName("android.app.ActivityManager").getMethod("getCurrentUser").invoke(null);
        } catch (Throwable ignored) {
        }

        Method get = null;
        for (Method m : amClass.getMethods()) {
            if (m.getName().equals("getContentProviderExternal")) {
                get = m;
                break;
            }
        }
        if (get == null) throw new NoSuchMethodException("getContentProviderExternal");
        final IBinder token = new Binder();
        Class<?>[] gt = get.getParameterTypes();
        Object[] ga = new Object[gt.length];
        int strings = 0;
        for (int k = 0; k < gt.length; k++) {
            if (gt[k] == String.class) ga[k] = (strings++ == 0) ? authority : "mv-hotspot";
            else if (gt[k] == int.class) ga[k] = userId;
            else if (gt[k] == IBinder.class) ga[k] = token;
        }
        Object holder = get.invoke(am, ga);
        if (holder == null) throw new IllegalStateException("provider " + authority + " not found");
        try {
            Object provider = holder.getClass().getField("provider").get(holder);
            if (provider == null) throw new IllegalStateException("provider " + authority + " is not running");

            android.os.Bundle extras = new android.os.Bundle();
            extras.putString(HotspotMain.EXTRA_NONCE, nonce);
            extras.putBinder(HotspotMain.KEY_BINDER, this);
            Object reply = invokeProviderCall(provider, authority, extras);
            return reply instanceof android.os.Bundle && ((android.os.Bundle) reply).getBoolean("accepted");
        } finally {
            try {
                for (Method m : amClass.getMethods()) {
                    if (m.getName().equals("removeContentProviderExternalAsUser")) {
                        m.invoke(am, authority, token, userId);
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** Reserved Shizuku transaction: the app unbound with remove=true, or it died. */
    @Override
    public void destroy() {
        try {
            stop();
        } catch (Throwable t) {
            Log.w(TAG, "destroy: " + t);
        }
        System.exit(0);
    }

    // ------------------------------------------------------------- start-up

    private void parseOptions(String options) {
        wantWifi = true;
        wantUsb = false;
        maxClients = 0;
        useRootRouting = false;
        try {
            JSONObject o = new JSONObject(options == null || options.isEmpty() ? "{}" : options);
            wantWifi = o.optBoolean("wifi", true);
            wantUsb = o.optBoolean("usb", false);
            maxClients = Math.max(0, o.optInt("maxClients", 0));
            useRootRouting = o.optBoolean("rootRouting", false);
        } catch (JSONException ignored) {
        }
        if (!wantWifi && !wantUsb) wantWifi = true;
    }

    private void bringUpTun() throws Exception {
        List<LinkAddress> addresses = new ArrayList<>();
        addresses.add(linkAddress(InetAddress.getByName(TUN_ADDRESS), TUN_PREFIX));
        addresses.add(linkAddress(InetAddress.getByName(TUN_ADDRESS_V6), TUN_PREFIX_V6));

        tunInterface = createTunInterface(addresses);
        tunFd = (ParcelFileDescriptor) tunInterface.getClass().getMethod("getFileDescriptor").invoke(tunInterface);
        interfaceName = (String) tunInterface.getClass().getMethod("getInterfaceName").invoke(tunInterface);

        setupTestNetwork(interfaceName);
        testNetwork = awaitNetwork(interfaceName, AVAILABILITY_TIMEOUT_MS);
        requestKeepAlive();
    }

    private void watchClient(IBinder lifetime) {
        if (lifetime == null) return;
        clientLifetime = lifetime;
        clientDeath = () -> {
            note("the app went away, ending the session");
            stop();
        };
        try {
            lifetime.linkToDeath(clientDeath, 0);
        } catch (Throwable t) {
            clientDeath = null;
            clientLifetime = null;
            note("could not watch the app process: " + rootMessage(t));
        }
    }

    /**
     * Last line of defence when this process exits with a session up (Shizuku stopped, killed
     * by the user...): drop the downstream so clients are not left on a dead upstream.
     */
    private void installShutdownHook() {
        if (shutdownHook != null) return;
        Thread hook = new Thread(() -> {
            try {
                stop();
            } catch (Throwable ignored) {
            }
        }, "mv-hotspot-exit");
        try {
            Runtime.getRuntime().addShutdownHook(hook);
            shutdownHook = hook;
        } catch (Throwable t) {
            note("shutdown hook not installed: " + rootMessage(t));
        }
    }

    private void removeShutdownHook() {
        Thread hook = shutdownHook;
        shutdownHook = null;
        if (hook == null) return;
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------- teardown

    /** Releases everything this session created. Returns a problem description or null. Holds {@link #lock}. */
    private String teardownLocked() {
        stopWatchdog();
        unwatchClient();
        removeShutdownHook();

        String problem = null;
        Set<Integer> types = snapshotStarted();
        if (!types.isEmpty()) {
            problem = releaseDownstream(types);
        }
        if (rootRouting != null) {
            if (problem != null) return problem;
            try {
                rootRouting.release();
                rootRouting = null;
                rootCounterBaseline = null;
            } catch (IOException e) {
                return "could not remove the kernel routing rules: " + e.getMessage();
            }
        }
        started.clear();

        if (preferSet) {
            releaseUpstreamSelection(interfaceName);
            preferSet = false;
        }

        if (keepAlive != null) {
            try {
                connectivity().unregisterNetworkCallback(keepAlive);
            } catch (Throwable t) {
                note("unregisterNetworkCallback: " + rootMessage(t));
            }
            keepAlive = null;
        }
        if (testNetwork != null) {
            try {
                teardownTestNetwork(testNetwork);
            } catch (Throwable t) {
                note("teardownTestNetwork: " + rootMessage(t));
            }
            testNetwork = null;
        }
        if (tunFd != null) {
            try {
                tunFd.close();
            } catch (IOException ignored) {
            }
            tunFd = null;
        }
        tunInterface = null;
        interfaceName = null;
        activeSince = 0;
        clientCount = 0;
        clientNames = new JSONObject();

        note(problem == null ? "session stopped; downstream confirmed down" : "teardown: " + problem);
        return problem;
    }

    private void unwatchClient() {
        IBinder b = clientLifetime;
        IBinder.DeathRecipient d = clientDeath;
        clientLifetime = null;
        clientDeath = null;
        if (b != null && d != null) {
            try {
                b.unlinkToDeath(d, 0);
            } catch (Throwable ignored) {
            }
        }
    }

    /** A failed start or a failed session: undo what was done and report why. Holds {@link #lock}. */
    private void fail(String where, Throwable t) {
        String why = where + ": " + rootMessage(t);
        Log.e(TAG, why, t);
        note("FAILED " + why);
        String teardown = teardownLocked();
        state = State.ERROR;
        detail = teardown == null ? why : why + "; teardown incomplete: " + teardown;
    }

    private Set<Integer> snapshotStarted() {
        synchronized (started) {
            return new LinkedHashSet<>(started);
        }
    }

    // ------------------------------------------------------------- watchdog

    private void startWatchdog() {
        stopWatchdog();
        final String expected = interfaceName;
        final RootHotspotRouting routing = rootRouting;
        Thread t = new Thread(() -> {
            if (routing == null) watchdogLoop(expected);
            else watchRootRouting(routing);
        }, "mv-hotspot-watchdog");
        t.setDaemon(true);
        watchdog = t;
        t.start();
    }

    private void stopWatchdog() {
        Thread t = watchdog;
        watchdog = null;
        if (t != null && t != Thread.currentThread()) t.interrupt();
    }

    private void watchdogLoop(String expected) {
        int strikes = 0;
        String lastKind = "";
        int round = 0;
        while (watchdog == Thread.currentThread()) {
            try {
                Thread.sleep(WATCHDOG_INTERVAL_MS);
            } catch (InterruptedException e) {
                return;
            }
            if (watchdog != Thread.currentThread()) return;

            Observation obs = observe();
            List<String> live = obs.liveNames(expected);
            String kind;
            if (obs.timedOut) kind = "timeout";
            else if (live.isEmpty()) kind = "absent";
            else if (allEqual(live, expected)) kind = "ok";
            else kind = "drift";

            if ("ok".equals(kind)) {
                strikes = 0;
            } else {
                strikes = kind.equals(lastKind) ? strikes + 1 : 1;
                int allowed = "absent".equals(kind) ? ABSENT_STRIKES : DRIFT_STRIKES;
                if (strikes >= allowed) {
                    String problem = "drift".equals(kind)
                            ? "upstream drifted from " + expected + " to " + live
                            : "upstream check " + kind + " " + strikes + " times, expected " + expected;
                    synchronized (lock) {
                        if (watchdog != Thread.currentThread()) return;
                        watchdog = null;
                        fail("watchdog", new IllegalStateException(problem));
                    }
                    return;
                }
                note("watchdog strike " + strikes + "/" + allowed + ": " + kind + " " + live);
            }
            lastKind = kind;

            if ((++round & 1) == 0) {                   // clients are a nicety: every other round
                refreshClients(obs);
            }
        }
    }

    private void watchRootRouting(RootHotspotRouting routing) {
        while (watchdog == Thread.currentThread()) {
            sleep(WATCHDOG_INTERVAL_MS);
            synchronized (lock) {
                if (watchdog != Thread.currentThread()) return;
                try {
                    routing.verify(rootDownstreams());
                    refreshClients(observe());
                } catch (IOException e) {
                    watchdog = null;
                    fail("root routing", e);
                    return;
                }
            }
        }
    }

    private static boolean allEqual(List<String> names, String expected) {
        for (String n : names) if (!n.equals(expected)) return false;
        return true;
    }

    // ------------------------------------------------------------- status

    private String statusLocked() {
        JSONObject o = new JSONObject();
        try {
            o.put("state", state.name());
            o.put("detail", detail);
            o.put("interface", interfaceName == null ? JSONObject.NULL : interfaceName);
            long[] traffic = new long[2];
            if (rootRouting != null && rootCounterBaseline != null) {
                long[] current = rootClientCounters();
                traffic[0] = Math.max(0, current[0] - rootCounterBaseline[0]);
                traffic[1] = Math.max(0, current[1] - rootCounterBaseline[1]);
            } else if (rootRouting == null && interfaceName != null) traffic = readCounters(interfaceName);
            o.put("bytesUp", traffic[0]);
            o.put("bytesDown", traffic[1]);
            o.put("clientCount", state == State.ACTIVE ? clientCount : 0);
            if (state == State.ACTIVE) o.put("clientNames", clientNames);
            o.put("activeSince", activeSince);
            o.put("wifi", wantWifi);
            o.put("usb", wantUsb);
            JSONArray lines = new JSONArray();
            for (String l : log) lines.put(l);
            o.put("log", lines);
        } catch (JSONException ignored) {
        }
        return o.toString();
    }

    private void note(String line) {
        Log.i(TAG, line);
        synchronized (log) {
            log.addLast(line);
            while (log.size() > LOG_LINES) log.removeFirst();
        }
    }

    /** {up, down} in bytes from the clients' point of view (kernel tx = towards xray = upload). */
    private static long[] readCounters(String iface) {
        try (BufferedReader r = new BufferedReader(new FileReader(new File("/proc/net/dev")))) {
            String line;
            while ((line = r.readLine()) != null) {
                String s = line.trim();
                if (!s.startsWith(iface + ":")) continue;
                String[] f = s.substring(iface.length() + 1).trim().split("\\s+");
                if (f.length > 8) return new long[]{Long.parseLong(f[8]), Long.parseLong(f[0])};
            }
        } catch (IOException | NumberFormatException ignored) {
        }
        return new long[]{0, 0};
    }

    private long[] rootClientCounters() {
        long[] totals = new long[2];
        for (String name : rootRouting.downstreams()) {
            long[] counters = readCounters(name);
            // Here we are reading the client-facing interface, so RX is upload.
            totals[0] += counters[1];
            totals[1] += counters[0];
        }
        return totals;
    }

    // ----------------------------------------------------- test network (hidden API)

    private Context shell() {
        if (shellContext == null) shellContext = asShellContext(baseContext);
        return shellContext;
    }

    private ConnectivityManager connectivity() {
        return (ConnectivityManager) shell().getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @SuppressLint("WrongConstant")
    private Object testNetworkManager() {
        return shell().getSystemService("test_network");
    }

    /** The shell-attributed Context is the one thing every other check depends on. */
    private boolean contextUsable(JSONObject into) {
        try {
            shell();
            return true;
        } catch (Throwable t) {
            try {
                into.put("reason", rootMessage(t));
            } catch (JSONException ignored) {
            }
            return false;
        }
    }

    private boolean testNetworkAvailable() {
        try {
            Class.forName("android.net.TestNetworkManager");
            return testNetworkManager() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean preferTestNetworksAvailable() {
        try {
            Class.forName("android.net.TetheringManager").getMethod("setPreferTestNetworks", boolean.class);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static LinkAddress linkAddress(InetAddress address, int prefix) throws Exception {
        // The (InetAddress, int) constructor is package-private.
        Constructor<LinkAddress> c = LinkAddress.class.getDeclaredConstructor(InetAddress.class, int.class);
        c.setAccessible(true);
        return c.newInstance(address, prefix);
    }

    private Object createTunInterface(List<LinkAddress> addresses) throws Exception {
        Object manager = testNetworkManager();
        if (manager == null) throw new IllegalStateException("the test_network service is unavailable");
        Class<?> owner = Class.forName("android.net.TestNetworkManager");

        // Two overloads exist across releases (Collection, LinkAddress[]); both get both families.
        try {
            Method m = owner.getMethod("createTunInterface", Collection.class);
            Object r = m.invoke(manager, addresses);
            if (r != null) return r;
        } catch (NoSuchMethodException ignored) {
        } catch (InvocationTargetException e) {
            note("createTunInterface(Collection): " + rootMessage(e));
        }
        Method m = owner.getMethod("createTunInterface", Class.forName("[Landroid.net.LinkAddress;"));
        Object arr = Array.newInstance(LinkAddress.class, addresses.size());
        for (int i = 0; i < addresses.size(); i++) Array.set(arr, i, addresses.get(i));
        Object r = m.invoke(manager, arr);
        if (r == null) throw new IllegalStateException("createTunInterface returned null");
        return r;
    }

    private void setupTestNetwork(String iface) throws Exception {
        Object manager = testNetworkManager();
        if (manager == null) throw new IllegalStateException("the test_network service is unavailable");
        Class<?> owner = Class.forName("android.net.TestNetworkManager");

        LinkProperties lp = new LinkProperties();
        lp.setInterfaceName(iface);
        Method addDns = LinkProperties.class.getMethod("addDnsServer", InetAddress.class);
        for (String dns : TUN_DNS) addDns.invoke(lp, InetAddress.getByName(dns));

        // (LinkProperties, boolean isMetered, IBinder): needed so the network carries IPv6 DNS
        // servers, without which tethering does not provision IPv6 downstream.
        try {
            Method m = owner.getMethod("setupTestNetwork", LinkProperties.class, boolean.class, IBinder.class);
            m.invoke(manager, lp, true, testNetworkLifetime);
            return;
        } catch (NoSuchMethodException ignored) {
        } catch (InvocationTargetException e) {
            note("setupTestNetwork(LinkProperties): " + rootMessage(e));
        }
        Method m = owner.getMethod("setupTestNetwork", String.class, IBinder.class);
        m.invoke(manager, iface, testNetworkLifetime);
    }

    private void teardownTestNetwork(Network network) throws Exception {
        Object manager = testNetworkManager();
        if (manager == null) return;
        Class.forName("android.net.TestNetworkManager")
                .getMethod("teardownTestNetwork", Network.class).invoke(manager, network);
    }

    private Network awaitNetwork(String iface, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        ConnectivityManager cm = connectivity();
        while (System.currentTimeMillis() < deadline) {
            for (Network n : cm.getAllNetworks()) {
                LinkProperties lp = cm.getLinkProperties(n);
                if (lp != null && iface.equals(lp.getInterfaceName())) return n;
            }
            Thread.sleep(200);
        }
        throw new IllegalStateException("test network '" + iface + "' did not become available within " + timeoutMs + " ms");
    }

    /** Without an outstanding request the test network is lingered away within seconds. */
    private void requestKeepAlive() {
        NetworkRequest request = new NetworkRequest.Builder()
                .clearCapabilities()
                .addTransportType(transportTest())
                .build();
        ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
        };
        try {
            connectivity().requestNetwork(request, cb);
            keepAlive = cb;
        } catch (RuntimeException e) {
            throw new IllegalStateException("could not hold the test network, it would be lingered away: " + e.getMessage(), e);
        }
    }

    private static int transportTest() {
        try {
            return NetworkCapabilities.class.getField("TRANSPORT_TEST").getInt(null);
        } catch (Throwable t) {
            return 7;                           // AOSP value
        }
    }

    // ------------------------------------------------------ tethering (hidden API)

    private Object tetheringManager() {
        @SuppressLint("WrongConstant") Object m = shell().getSystemService("tethering");
        if (m == null) throw new IllegalStateException("the tethering service is unavailable");
        return m;
    }

    private void setPreferTestNetworks(boolean prefer) throws Exception {
        Method m = Class.forName("android.net.TetheringManager").getMethod("setPreferTestNetworks", boolean.class);
        m.invoke(tetheringManager(), prefer);
    }

    private void restartDownstream() throws Exception {
        List<Integer> types = new ArrayList<>();
        if (wantWifi) types.add(TETHERING_WIFI);
        if (wantUsb) types.add(TETHERING_USB);
        Object wifiConfig = wantWifi && maxClients > 0 ? cappedWifiConfig() : null;

        // Stopping first makes the tethering stack re-run upstream selection. USB is only stopped
        // when it is up: stopping it with nothing running can reset the USB function.
        List<Integer> toStop = new ArrayList<>();
        Set<Integer> up = currentTetheredTypes();
        for (int t : types) {
            if (t != TETHERING_USB || up.contains(TETHERING_USB)) toStop.add(t);
        }
        stopTethering(toStop);

        List<String> failures = new ArrayList<>();
        Set<Integer> launched = new LinkedHashSet<>();
        for (int t : types) {
            // A vendor can report failure and still asynchronously create a downstream.
            if (rootRouting != null) {
                synchronized (started) {
                    started.add(t);
                }
            }
            String[] r = t == TETHERING_WIFI && wifiConfig != null
                    ? startViaWifiManager(wifiConfig) : startTethering(t);
            if ("ok".equals(r[0])) {
                synchronized (started) {
                    started.add(t);
                }
                launched.add(t);
                note(typeLabel(t) + " started");
            } else {
                failures.add(typeLabel(t) + " did not start (" + r[1] + ")");
                if (t == TETHERING_WIFI && wifiConfig != null) {
                    throw new IllegalStateException(join(failures, "; "));
                }
            }
        }
        if (launched.isEmpty() || (rootRouting != null && wantWifi && !launched.contains(TETHERING_WIFI))) {
            throw new IllegalStateException(join(failures, "; "));
        }
        for (String f : failures) note(f);

        long deadline = System.currentTimeMillis() + DOWNSTREAM_SETTLE_MS;
        Set<Integer> want = launched;
        while (System.currentTimeMillis() < deadline) {
            Set<Integer> now = currentTetheredTypes();
            if (rootRouting != null) {
                if (now.containsAll(want)) {
                    note("downstream tethered");
                    return;
                }
                Thread.sleep(500);
                continue;
            }
            for (int t : want) {
                if (wifiConfig != null && t != TETHERING_WIFI) continue;
                if (now.contains(t)) {
                    note("downstream tethered");
                    return;
                }
            }
            Thread.sleep(500);
        }
        String hint = want.contains(TETHERING_USB) && !want.contains(TETHERING_WIFI)
                ? " (is a USB cable connected to a computer?)" : "";
        throw new IllegalStateException("no downstream became tethered within " + DOWNSTREAM_SETTLE_MS + " ms" + hint);
    }

    private static String typeLabel(int type) {
        return type == TETHERING_USB ? "USB tethering" : "hotspot";
    }

    private void stopTethering(Collection<Integer> types) {
        if (types.isEmpty()) return;
        for (int type : types) {
            try {
                if (useRootRouting && Build.VERSION.SDK_INT < 30) {
                    Object manager = legacyConnectivityService();
                    Class<?> service = Class.forName("android.net.IConnectivityManager");
                    try {
                        service.getMethod("stopTethering", int.class, String.class).invoke(manager, type, callerPackage());
                    } catch (NoSuchMethodException e) {
                        service.getMethod("stopTethering", int.class).invoke(manager, type);
                    }
                } else {
                    Class.forName("android.net.TetheringManager").getMethod("stopTethering", int.class)
                            .invoke(tetheringManager(), type);
                }
            } catch (Throwable t) {
                note("stopTethering(" + type + "): " + rootMessage(t));
            }
        }
        sleep(STOP_SETTLE_MS);
    }

    /** {"ok"|"fail", detail}. */
    private String[] startTethering(int type) {
        if (useRootRouting && Build.VERSION.SDK_INT < 30) return startLegacyTethering(type);
        String[] viaTethering = startViaTetheringManager(type);
        if ("ok".equals(viaTethering[0]) || type != TETHERING_WIFI) return viaTethering;
        String[] viaWifi = startViaWifiManager(null);
        if ("ok".equals(viaWifi[0])) return viaWifi;
        return new String[]{"fail", "tethering[" + viaTethering[1] + "]; wifiManager[" + viaWifi[1] + "]"};
    }

    private static Object legacyConnectivityService() throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, Context.CONNECTIVITY_SERVICE);
        if (binder == null) throw new IOException("Android connectivity service is unavailable");
        return Class.forName("android.net.IConnectivityManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, binder);
    }

    private String[] startLegacyTethering(int type) {
        CountDownLatch done = new CountDownLatch(1);
        int[] result = {-1};
        ResultReceiver receiver = new ResultReceiver(new Handler(Looper.getMainLooper())) {
            @Override
            protected void onReceiveResult(int code, android.os.Bundle data) {
                result[0] = code;
                done.countDown();
            }
        };
        try {
            Class<?> service = Class.forName("android.net.IConnectivityManager");
            Object manager = legacyConnectivityService();
            try {
                service.getMethod("startTethering", int.class, ResultReceiver.class, boolean.class, String.class)
                        .invoke(manager, type, receiver, false, callerPackage());
            } catch (NoSuchMethodException e) {
                service.getMethod("startTethering", int.class, ResultReceiver.class, boolean.class)
                        .invoke(manager, type, receiver, false);
            }
            if (!done.await(START_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return new String[]{"fail", "timed out"};
            return result[0] == 0 ? new String[]{"ok", "started"} : new String[]{"fail", "Android error " + result[0]};
        } catch (Throwable t) {
            return new String[]{"fail", rootMessage(t)};
        }
    }

    private String[] startViaTetheringManager(int type) {
        String[] exempt = startTetheringRequest(type, true);
        if ("ok".equals(exempt[0])) return exempt;
        String[] plain = startTetheringRequest(type, false);
        if ("ok".equals(plain[0])) return plain;
        return new String[]{"fail", "exempt[" + exempt[1] + "]; plain[" + plain[1] + "]"};
    }

    private String[] startTetheringRequest(int type, boolean exemptFromEntitlement) {
        final Object request;
        try {
            request = buildTetheringRequest(type, exemptFromEntitlement);
        } catch (Throwable t) {
            return new String[]{"fail", "buildTetheringRequest: " + rootMessage(t)};
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] result = {"no callback"};
        try {
            Class<?> callbackClass = Class.forName("android.net.TetheringManager$StartTetheringCallback");
            Object callback = Proxy.newProxyInstance(callbackClass.getClassLoader(), new Class<?>[]{callbackClass},
                    (proxy, method, args) -> {
                        String n = method.getName();
                        if ("onTetheringStarted".equals(n)) {
                            result[0] = "ok";
                            latch.countDown();
                        } else if ("onTetheringFailed".equals(n)) {
                            Object code = args != null && args.length > 0 ? args[0] : null;
                            result[0] = "onTetheringFailed(error=" + code + ")";
                            latch.countDown();
                        } else if ("hashCode".equals(n)) {
                            return System.identityHashCode(proxy);
                        } else if ("equals".equals(n)) {
                            return args != null && args.length == 1 && proxy == args[0];
                        } else if ("toString".equals(n)) {
                            return "StartTetheringCallback";
                        }
                        return null;
                    });
            Class<?> requestClass = Class.forName("android.net.TetheringManager$TetheringRequest");
            Method start = Class.forName("android.net.TetheringManager")
                    .getMethod("startTethering", requestClass, Executor.class, callbackClass);
            final Handler main = new Handler(Looper.getMainLooper());
            start.invoke(tetheringManager(), request, (Executor) main::post, callback);
            boolean done = latch.await(START_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            return new String[]{done && "ok".equals(result[0]) ? "ok" : "fail", done ? result[0] : "timed out"};
        } catch (Throwable t) {
            return new String[]{"fail", "startTethering: " + rootMessage(t)};
        }
    }

    private static Object buildTetheringRequest(int type, boolean exemptFromEntitlement) throws Exception {
        Class<?> builderClass = Class.forName("android.net.TetheringManager$TetheringRequest$Builder");
        Object builder = builderClass.getConstructor(int.class).newInstance(type);
        if (exemptFromEntitlement) {
            try {
                builderClass.getDeclaredMethod("setExemptFromEntitlementCheck", boolean.class).invoke(builder, true);
            } catch (Throwable ignored) {
            }
        }
        return builderClass.getMethod("build").invoke(builder);
    }

    /** Use the saved SSID, password and security mode with this session's connection limit. */
    private Object cappedWifiConfig() throws Exception {
        if (Build.VERSION.SDK_INT < 30) throw new IOException("this Android version cannot apply the requested client limit");
        Object wifi = shell().getSystemService(Context.WIFI_SERVICE);
        if (wifi == null) throw new IllegalStateException("wifi service unavailable");
        Object saved = wifi.getClass().getMethod("getSoftApConfiguration").invoke(wifi);
        if (saved == null) throw new IllegalStateException("cannot read the saved hotspot configuration");
        Class<?> config = Class.forName("android.net.wifi.SoftApConfiguration");
        Class<?> builderType = Class.forName("android.net.wifi.SoftApConfiguration$Builder");
        Object builder = builderType.getConstructor(config).newInstance(saved);
        builderType.getMethod("setMaxNumberOfClients", int.class).invoke(builder, maxClients);
        return builderType.getMethod("build").invoke(builder);
    }

    /** A null configuration uses the Android settings. */
    private String[] startViaWifiManager(Object config) {
        try {
            Object wifi = shell().getSystemService(Context.WIFI_SERVICE);
            if (wifi == null) return new String[]{"fail", "wifi service unavailable"};
            Class<?> cfg = Class.forName("android.net.wifi.SoftApConfiguration");
            Method m = wifi.getClass().getMethod("startTetheredHotspot", cfg);
            Object accepted = m.invoke(wifi, config);
            return Boolean.TRUE.equals(accepted)
                    ? new String[]{"ok", "startTetheredHotspot accepted"}
                    : new String[]{"fail", "startTetheredHotspot returned false"};
        } catch (Throwable t) {
            return new String[]{"fail", "startTetheredHotspot: " + rootMessage(t)};
        }
    }

    /** Stops the given downstreams, retrying while one stays tethered (the stop lands asynchronously). */
    private String releaseDownstream(Set<Integer> types) {
        boolean accepted = false;
        for (int attempt = 1; attempt <= DOWNSTREAM_STOP_ATTEMPTS; attempt++) {
            stopTethering(types);
            accepted = true;
            Set<Integer> still;
            try {
                still = currentTetheredTypes();
            } catch (IOException e) {
                return "could not verify that Android stopped tethering: " + e.getMessage();
            }
            boolean any = false;
            for (int t : types) any |= still.contains(t);
            if (!any) return null;
            if (attempt == DOWNSTREAM_STOP_ATTEMPTS) return "downstream still tethered after " + attempt + " attempts";
            note("downstream still tethered; retrying stopTethering");
        }
        return accepted ? null : "downstream did not release";
    }

    private void releaseUpstreamSelection(String iface) {
        try {
            setPreferTestNetworks(false);
        } catch (Throwable t) {
            note("could not clear the test-network preference: " + rootMessage(t)
                    + "; the upstream stays selected and the next start may fail");
            return;
        }
        if (iface == null) return;
        long deadline = System.currentTimeMillis() + UPSTREAM_RELEASE_MS;
        while (System.currentTimeMillis() < deadline) {
            if (!observe().names.contains(iface)) {
                note("upstream released: tethering moved off " + iface);
                return;
            }
            sleep(500);
        }
        note("upstream still reads " + iface + " after " + UPSTREAM_RELEASE_MS + " ms; releasing anyway");
    }

    /** Tethering must report the TUN, and only the TUN, as its upstream before the session counts as up. */
    private void verifyUpstream(String iface) throws InterruptedException {
        long deadline = System.currentTimeMillis() + UPSTREAM_SETTLE_MS;
        List<String> live = observe().liveNames(iface);
        while (System.currentTimeMillis() < deadline) {
            if (!live.isEmpty() && allEqual(live, iface)) return;
            Thread.sleep(500);
            live = observe().liveNames(iface);
        }
        throw new IllegalStateException("expected only " + iface + " as the tethering upstream, tethering reports " + live
                + " (clients would bypass the proxy, so the session is not started)");
    }

    // ------------------------------------------------------------ dumpsys

    private static final String[] UPSTREAM_HINTS = {
            "current upstream interface(s):", "current upstream:", "selected upstream:",
            "upstream network:", "mCurrentUpstream"};
    private static final Pattern INTERFACE_PATTERN = Pattern.compile(
            "\\b(testtun\\d+|wlan\\d+|rmnet[a-z_]*\\d*|eth\\d+|ap\\d+|swlan\\d+|ccmni\\d+|seth_\\w+|wwan\\d+|usb\\d+|rndis\\d+|ncm\\d+)\\b");
    private static final Pattern TETHERED_STATE = Pattern.compile("^\\s*([\\w.-]+)\\s+-\\s+TetheredState\\s+-");
    private static final Pattern USB_IFACE = Pattern.compile("^(rndis|ncm|usb)\\d*$");
    private static final Pattern UNSHARED_IFACE = Pattern.compile("^(bt-pan|eth\\d+)$");
    private static final Pattern CLIENTS = Pattern.compile("getConnectedClientList\\(\\)\\.size\\(\\):\\s*(\\d+)");

    private static final class Observation {
        final String raw;
        final List<String> names;
        final boolean timedOut;

        Observation(String raw, List<String> names, boolean timedOut) {
            this.raw = raw;
            this.names = names;
            this.timedOut = timedOut;
        }

        /** Upstream names that still exist; the TUN is trusted even before /sys shows it. */
        List<String> liveNames(String owned) {
            List<String> live = new ArrayList<>();
            for (String n : names) {
                if (n.equals(owned) || new File("/sys/class/net/" + n).exists()) live.add(n);
            }
            return live;
        }
    }

    private Observation observe() {
        String[] r = dumpsys("tethering", 3_000);
        boolean timedOut = r[1] != null;
        String raw = r[0];
        List<String> names = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            boolean hint = false;
            for (String h : UPSTREAM_HINTS) {
                if (t.regionMatches(true, 0, h, 0, h.length())) {
                    hint = true;
                    break;
                }
            }
            if (!hint) continue;
            Matcher m = INTERFACE_PATTERN.matcher(t);
            while (m.find()) {
                if (!names.contains(m.group(1))) names.add(m.group(1));
            }
        }
        return new Observation(raw, names, timedOut);
    }

    private Set<Integer> tetheredTypes() {
        Set<Integer> out = new LinkedHashSet<>();
        Observation o = observe();
        if (o.timedOut) return out;
        for (String line : o.raw.split("\n")) {
            Matcher m = TETHERED_STATE.matcher(line);
            if (!m.find()) continue;
            String name = m.group(1);
            if (USB_IFACE.matcher(name).matches()) out.add(TETHERING_USB);
            else if (!UNSHARED_IFACE.matcher(name).matches()) out.add(TETHERING_WIFI);   // any other name is the hotspot
        }
        return out;
    }

    private Set<Integer> currentTetheredTypes() throws IOException {
        if (rootRouting == null) return tetheredTypes();
        Set<Integer> types = new LinkedHashSet<>();
        for (String name : reportedDownstreams()) {
            if (!UNSHARED_IFACE.matcher(name).matches()) types.add(downstreamType(name));
        }
        return types;
    }

    private Set<String> rootDownstreams() throws IOException {
        Set<String> names = reportedDownstreams();
        Set<Integer> wanted = snapshotStarted();
        names.removeIf(name -> UNSHARED_IFACE.matcher(name).matches() || !wanted.contains(downstreamType(name)));
        return names;
    }

    private static int downstreamType(String name) {
        return USB_IFACE.matcher(name).matches() ? TETHERING_USB : TETHERING_WIFI;
    }

    private Set<String> reportedDownstreams() throws IOException {
        Set<String> names = new LinkedHashSet<>();
        try {
            Object service = Build.VERSION.SDK_INT >= 30 ? tetheringManager() : legacyConnectivityService();
            Class<?> owner = Class.forName(Build.VERSION.SDK_INT >= 30
                    ? "android.net.TetheringManager" : "android.net.IConnectivityManager");
            String[] interfaces = (String[]) owner.getMethod("getTetheredIfaces").invoke(service);
            if (interfaces == null) throw new IOException("Android returned no tethering state");
            java.util.Collections.addAll(names, interfaces);
            return names;
        } catch (Exception e) {
            if (Build.VERSION.SDK_INT < 30) throw new IOException(rootMessage(e), e);
        }
        Observation observation = observe();
        if (observation.timedOut || !observation.raw.contains("Tether state:")) {
            throw new IOException("could not read Android's tethering interfaces");
        }
        for (String line : observation.raw.split("\n")) {
            Matcher match = TETHERED_STATE.matcher(line);
            if (match.find()) names.add(match.group(1));
        }
        return names;
    }

    private void refreshClients(Observation tethering) {
        long now = System.currentTimeMillis();
        if (now - clientCountAt < 10_000) return;
        clientNames = tetheredClientNames();
        clientCountAt = now;
        int wifi = 0;
        if (wantWifi) {
            String[] w = dumpsys("wifi", 3_000);
            if (w[1] != null) return;
            Matcher m = CLIENTS.matcher(w[0]);
            while (m.find()) wifi = Math.max(wifi, Integer.parseInt(m.group(1)));
        }
        int usb = 0;
        if (wantUsb && !tethering.timedOut) {
            for (String line : tethering.raw.split("\n")) {
                Matcher m = TETHERED_STATE.matcher(line);
                if (m.find() && USB_IFACE.matcher(m.group(1)).matches()) usb++;
            }
        }
        int total = wifi + usb;
        if (total != clientCount) note("clients: " + total + " now sharing");
        clientCount = total;
    }

    private JSONObject tetheredClientNames() {
        JSONObject names = new JSONObject();
        try {
            Object tethering = tetheringManager();
            Class<?> type = Class.forName("android.net.TetheringManager$TetheringEventCallback");
            CountDownLatch ready = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicReference<JSONObject> result =
                    new java.util.concurrent.atomic.AtomicReference<>(names);
            Object callback = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "hashCode": return System.identityHashCode(proxy);
                            case "equals": return proxy == args[0];
                            case "toString": return "GC V2Ray tethered clients";
                            case "onClientsChanged":
                                if (args[0] instanceof Iterable) {
                                    result.set(collectClientNames((Iterable<?>) args[0]));
                                }
                                ready.countDown();
                                break;
                            default: break;
                        }
                        return null;
                    });
            Method register = tethering.getClass().getMethod("registerTetheringEventCallback", Executor.class, type);
            Method unregister = tethering.getClass().getMethod("unregisterTetheringEventCallback", type);
            register.invoke(tethering, (Executor) Runnable::run, callback);
            try {
                ready.await(600, TimeUnit.MILLISECONDS);
                names = result.get();
            } finally {
                unregister.invoke(tethering, callback);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Client names are optional in tethering and on some ROMs this callback is restricted.
        }
        return names.length() == 0 ? legacyDhcpNames() : names;
    }

    private static JSONObject legacyDhcpNames() {
        JSONObject names = new JSONObject();
        long now = System.currentTimeMillis() / 1_000;
        try (BufferedReader leases = new BufferedReader(new java.io.FileReader("/data/misc/dhcp/dnsmasq.leases"))) {
            for (int i = 0; i < 256; i++) {
                String line = leases.readLine();
                if (line == null) break;
                String[] fields = line.trim().split("\\s+");
                if (fields.length < 4 || !fields[1].matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}")
                        || !fields[0].matches("[0-9]{1,12}") || "*".equals(fields[3]) || fields[3].length() > 253) {
                    continue;
                }
                long expiry = Long.parseLong(fields[0]);
                if (expiry == 0 || expiry > now) names.put(fields[1].toLowerCase(java.util.Locale.ROOT), fields[3]);
            }
        } catch (IOException | JSONException | SecurityException ignored) {
        }
        return names;
    }

    private static JSONObject collectClientNames(Iterable<?> clients) {
        JSONObject names = new JSONObject();
        for (Object client : clients) {
            try {
                String mac = client.getClass().getMethod("getMacAddress").invoke(client).toString();
                Object entries = client.getClass().getMethod("getAddresses").invoke(client);
                if (!(entries instanceof Iterable)) continue;
                for (Object entry : (Iterable<?>) entries) {
                    String host = (String) entry.getClass().getMethod("getHostname").invoke(entry);
                    if (host == null || host.isEmpty() || host.length() > 253) continue;
                    names.put(mac, host);
                    break;
                }
            } catch (Exception ignored) {
            }
        }
        return names;
    }

    /** {stdout, timeoutMarker-or-null}. */
    private static String[] dumpsys(String service, long deadlineMs) {
        final StringBuilder out = new StringBuilder();
        java.lang.Process p = null;
        try {
            p = new ProcessBuilder("dumpsys", service).redirectErrorStream(true).start();
            final InputStream in = p.getInputStream();
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(in))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        synchronized (out) {
                            out.append(line).append('\n');
                        }
                    }
                } catch (IOException ignored) {
                }
            }, "mv-dumpsys");
            reader.setDaemon(true);
            reader.start();
            boolean exited = p.waitFor(deadlineMs, TimeUnit.MILLISECONDS);
            if (!exited) p.destroyForcibly();
            reader.join(500);
            synchronized (out) {
                return new String[]{out.toString(), !exited ? "timeout" : p.exitValue() == 0 ? null : "dumpsys failed"};
            }
        } catch (IOException e) {
            return new String[]{"", "io: " + e.getMessage()};
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (p != null) p.destroyForcibly();
            return new String[]{"", "interrupted"};
        }
    }

    // ------------------------------------------------------------ helpers

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }

    private static String rootMessage(Throwable t) {
        Throwable c = t;
        while ((c instanceof InvocationTargetException) && c.getCause() != null) c = c.getCause();
        String m = c.getMessage();
        return c.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }

    private static String callerPackage() {
        return android.os.Process.myUid() == 0 ? "root" : SHELL_PACKAGE;
    }

    // ------------------------------------------------- shell-identity Context

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static Context acquireSystemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object systemMain = at.getMethod("systemMain").invoke(null);
            return (Context) at.getMethod("getSystemContext").invoke(systemMain);
        } catch (Exception e) {
            throw new IllegalStateException("cannot acquire the system context: " + rootMessage(e), e);
        }
    }

    /**
     * The services check the caller's package against its UID, and the system context's package
     * is "android": re-attribute a context to com.android.shell so those checks line up with the
     * shell UID this process really runs as.
     */
    private static Context asShellContext(Context context) {
        try {
            Context rebased = context.createPackageContext(SHELL_PACKAGE, 0);
            if (Build.VERSION.SDK_INT >= 31) {
                java.lang.reflect.Field f = rebased.getClass().getDeclaredField("mAttributionSource");
                f.setAccessible(true);
                Object current = f.get(rebased);
                if (current == null) throw new IllegalStateException("mAttributionSource was null");
                f.set(rebased, current.getClass().getMethod("withPackageName", String.class).invoke(current, callerPackage()));
            } else {
                java.lang.reflect.Field f = rebased.getClass().getDeclaredField("mOpPackageName");
                f.setAccessible(true);
                f.set(rebased, callerPackage());
            }
            return rebased;
        } catch (Exception e) {
            throw new IllegalStateException("cannot attribute the context to " + SHELL_PACKAGE + ": " + rootMessage(e), e);
        }
    }
}
