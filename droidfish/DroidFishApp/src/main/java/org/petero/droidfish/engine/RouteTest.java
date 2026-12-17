package org.petero.droidfish.engine;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.petero.droidfish.engine.NetworkProfile.Route;
import org.petero.droidfish.engine.NetworkProfile.RouteKind;
import org.petero.droidfish.engine.ServerLink.Failure;
import org.petero.droidfish.engine.ServerLink.Problem;

/** Tests all routes to a server at the same time, then whether its engine answers.
 *  The connections are made by ServerLink, as for playing. */
public final class RouteTest {
    public enum State {
        WORKS,
        /** The server is there, but busy with another connection. */
        IN_USE,
        /** Failed, as it must or may on the network this device is on now. */
        NOT_HERE,
        FAILED,
    }

    /** Outcome for one route. */
    public static final class Result {
        /** HOME, TAILSCALE, INTERNET or RELAY. */
        public final RouteKind kind;
        public final String host;
        public final int port;
        public final State state;
        /** Null if the route works. */
        public final Problem problem;
        public final String detail;
        /** Time to connect and log in. */
        public final long millis;
        /** The server was found by the name it announces on the local network. If the
         *  route works, it has a new address; else something blocks the port. */
        public final boolean announced;
        /** Tailscale is off on this device. */
        public final boolean tailscaleOff;
        /** Fingerprint of a certificate that is not trusted, or "". */
        public final String fingerprint;

        private Result(RouteKind kind, Route route, State state, Failure failure, long millis,
                       boolean announced, boolean tailscaleOff) {
            this.kind = kind;
            this.host = route.host;
            this.port = route.port;
            this.state = state;
            this.problem = failure == null ? null : failure.problem;
            this.detail = failure == null || failure.getMessage() == null ? "" : failure.getMessage();
            this.millis = millis;
            this.announced = announced;
            this.tailscaleOff = tailscaleOff;
            this.fingerprint = failure == null ? "" : failure.fingerprint;
        }
    }

    /** Outcome for the engine, tested over the first route that worked. */
    public static final class EngineResult {
        /** Name the engine gives itself, or null if it did not answer. */
        public final String name;
        /** Null if the engine answered. */
        public final Problem problem;
        /** Engines on the server; empty if unknown. */
        public final List<String> offered;

        private EngineResult(String name, Problem problem, List<String> offered) {
            this.name = name;
            this.problem = problem;
            this.offered = Collections.unmodifiableList(offered);
        }
    }

    /** Called from background threads. */
    public interface Listener {
        void routeTested(Result result);
        void engineTested(EngineResult result);
        void finished();
    }

    private static final int REPLY_TIMEOUT_MS = 8000;
    private static final int ENGINE_TIMEOUT_MS = 20000;

    private final NetworkProfile profile;
    private final ServerLink.Finder finder;
    private final PhoneNetwork phone;
    private final Listener listener;
    private final NetworkFileLogger fileLog;

    private final List<Route> tested = new ArrayList<>();
    private final List<ServerLink> links = new ArrayList<>();
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicBoolean engineTaken = new AtomicBoolean();
    private volatile boolean cancelled;

    /** Logins are made one at a time, and the first rejection counts for all routes:
     *  several wrong tokens at once can make the server lock this device out. */
    private final Object loginLock = new Object();
    private Failure loginFailure;

    public RouteTest(NetworkProfile profile, ServerLink.Finder finder, PhoneNetwork phone,
                     Listener listener) {
        this(profile, finder, phone, listener, NetworkFileLogger.getInstance());
    }

    RouteTest(NetworkProfile profile, ServerLink.Finder finder, PhoneNetwork phone,
              Listener listener, NetworkFileLogger fileLog) {
        this.fileLog = fileLog;
        this.profile = profile;
        this.finder = finder;
        this.phone = phone;
        this.listener = listener;
        for (Route route : profile.routes())
            if (route.kind != RouteKind.MDNS) // Part of the home network test
                tested.add(route);
    }

    /** The kinds of routes that are tested, one result each, in order of use. */
    public List<RouteKind> kinds() {
        List<RouteKind> kinds = new ArrayList<>();
        for (Route route : tested)
            kinds.add(route.kind);
        return kinds;
    }

    public void start() {
        pending.set(tested.size());
        if (tested.isEmpty()) {
            listener.finished();
            return;
        }
        for (final Route route : tested) {
            Thread t = new Thread(() -> {
                try {
                    test(route);
                } finally {
                    if (pending.decrementAndGet() == 0 && !cancelled)
                        listener.finished();
                }
            }, "route test " + route.kind);
            t.setDaemon(true);
            t.start();
        }
    }

    /** Stop the test. The listener may still get a call that is in progress. */
    public void cancel() {
        cancelled = true;
        synchronized (links) {
            for (ServerLink link : links)
                link.close();
        }
    }

    private ServerLink newLink() {
        ServerLink link = new ServerLink(profile, finder, REPLY_TIMEOUT_MS, fileLog);
        synchronized (links) {
            links.add(link);
        }
        if (cancelled)
            link.close();
        return link;
    }

    private void test(Route route) {
        long start = System.nanoTime();
        ServerLink link = newLink();
        Failure failure;
        boolean announced = false;
        try {
            List<String> engines = connect(link, route);
            report(route, State.WORKS, null, start, false);
            testEngine(link, engines);
            return;
        } catch (Failure e) {
            link.close();
            failure = e;
        }
        if (route.kind == RouteKind.HOME && !profile.mdnsName.isEmpty() &&
                ServerLink.weight(failure.problem) == 0 && !cancelled) {
            // As when playing: the server may have a new address
            ServerLink found = newLink();
            Route mdns = null;
            for (Route r : profile.routes())
                if (r.kind == RouteKind.MDNS)
                    mdns = r;
            try {
                List<String> engines = connect(found, mdns);
                report(found.route(), State.WORKS, null, start, true);
                testEngine(found, engines);
                return;
            } catch (Failure e) {
                found.close();
                if (!found.route().host.isEmpty()) { // Announced, but not reached
                    announced = true;
                    route = found.route();
                    failure = e;
                }
            }
        }
        if (!cancelled)
            report(route, stateOf(route, failure, announced), failure, start, announced);
    }

    /** Connect, log in and get the engines, or null if each engine has its own port. */
    private List<String> connect(ServerLink link, Route route) throws Failure {
        link.open(route);
        synchronized (loginLock) {
            if (loginFailure != null)
                throw loginFailure;
            try {
                link.login();
            } catch (Failure e) {
                if (e.problem == Problem.LOGIN_FAILED)
                    loginFailure = e;
                throw e;
            }
        }
        return profile.engine.isEmpty() ? null : link.engines();
    }

    private void testEngine(ServerLink link, List<String> engines) {
        if (!engineTaken.compareAndSet(false, true)) {
            link.close();
            return;
        }
        List<String> offered = engines == null ? Collections.<String>emptyList() : engines;
        EngineResult result;
        try {
            if (engines != null && !engines.contains(profile.engine))
                throw new Failure(Problem.ENGINE_MISSING, link.route(), null, null);
            link.setReadTimeout(ENGINE_TIMEOUT_MS);
            if (engines != null)
                link.select(profile.engine);
            result = new EngineResult(link.engineName(), null, offered);
        } catch (Failure e) {
            result = new EngineResult(null, e.problem, offered);
        } finally {
            link.quit();
        }
        if (!cancelled)
            listener.engineTested(result);
    }

    private State stateOf(Route route, Failure failure, boolean announced) {
        if (failure.problem == Problem.RELAY_IN_USE)
            return State.IN_USE;
        if (route.kind == RouteKind.HOME && !announced && !mayReachHome(route.host))
            return State.NOT_HERE;
        // Most routers do not let a device inside use the address from outside
        if (route.kind == RouteKind.INTERNET && ServerLink.weight(failure.problem) < 2 &&
                !profile.host.isEmpty() && !profile.host.equals(route.host) &&
                NetworkProfile.kindOf(profile.host) == RouteKind.HOME && mayReachHome(profile.host))
            return State.NOT_HERE;
        return State.FAILED;
    }

    private boolean mayReachHome(String host) {
        try {
            InetAddress address = InetAddress.getByName(host);
            return !address.isSiteLocalAddress() || phone.mayReachHome(address);
        } catch (UnknownHostException e) {
            return true;
        }
    }

    private void report(Route route, State state, Failure failure, long start,
                        boolean announced) {
        if (cancelled)
            return;
        RouteKind kind = route.kind == RouteKind.MDNS ? RouteKind.HOME : route.kind;
        boolean tailscaleOff = kind == RouteKind.TAILSCALE && failure != null &&
                ServerLink.weight(failure.problem) == 0 && !phone.tailscaleMayBeOn();
        listener.routeTested(new Result(kind, route, state, failure,
                (System.nanoTime() - start) / 1000000, announced, tailscaleOff));
    }
}
