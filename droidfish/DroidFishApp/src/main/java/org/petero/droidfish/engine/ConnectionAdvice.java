package org.petero.droidfish.engine;

import org.petero.droidfish.R;
import org.petero.droidfish.engine.NetworkProfile.RouteKind;
import org.petero.droidfish.engine.RouteTest.EngineResult;
import org.petero.droidfish.engine.RouteTest.Result;
import org.petero.droidfish.engine.RouteTest.State;
import org.petero.droidfish.engine.ServerLink.Failure;
import org.petero.droidfish.engine.ServerLink.Problem;

import android.content.Context;
import android.text.TextUtils;

/** Says in plain words what happened to a connection and what to do about it. */
public final class ConnectionAdvice {
    private ConnectionAdvice() {}

    public static int title(RouteKind kind) {
        switch (kind) {
        case TAILSCALE: return R.string.conn_tailscale;
        case INTERNET:  return R.string.conn_internet;
        case RELAY:     return R.string.conn_relay;
        default:        return R.string.conn_home;
        }
    }

    public static int state(Result r) {
        if (r.tailscaleOff)
            return R.string.conn_state_off;
        switch (r.state) {
        case WORKS:    return R.string.conn_state_works;
        case IN_USE:   return R.string.conn_state_in_use;
        case NOT_HERE: return R.string.conn_state_not_here;
        default:       return R.string.conn_state_failed;
        }
    }

    /** What the test found out about one route. */
    public static String route(Context context, Result r) {
        if (r.state == State.WORKS)
            return r.announced
                    ? context.getString(R.string.conn_works_new_address, r.host, r.millis)
                    : context.getString(R.string.conn_works, r.host, r.millis);
        if (r.state == State.NOT_HERE)
            return context.getString(r.kind == RouteKind.INTERNET ? R.string.conn_internet_from_home
                                                                  : R.string.conn_home_away);
        if (r.tailscaleOff)
            return context.getString(R.string.conn_tailscale_off);
        if (r.announced && ServerLink.weight(r.problem) < 2)
            return context.getString(R.string.conn_home_blocked, r.port);
        return problem(context, r.kind, r.problem, r.host, r.port, r.detail);
    }

    /** Why the engine did not answer although the server did. */
    public static String engine(Context context, NetworkProfile profile, EngineResult r) {
        if (r.problem == Problem.SERVER_FULL)
            return context.getString(R.string.conn_server_full);
        if (r.problem != Problem.ENGINE_MISSING)
            return context.getString(R.string.conn_engine_silent);
        return context.getString(R.string.conn_engine_missing, profile.engine) +
                (r.offered.isEmpty() ? "" : " " + context.getString(R.string.conn_engine_offered,
                                                                    TextUtils.join(", ", r.offered)));
    }

    /** Short reason why a game could not use the server. */
    static String playFailure(Context context, NetworkProfile profile, Failure f) {
        if (f.problem == Problem.ENGINE_MISSING)
            return context.getString(R.string.conn_engine_missing, profile.engine);
        if (f.route == null || ServerLink.weight(f.problem) == 0)
            return context.getString(R.string.conn_play_no_answer);
        return failure(context, f);
    }

    /** Why one connection failed. */
    public static String failure(Context context, Failure f) {
        if (f.route == null)
            return context.getString(R.string.conn_not_configured);
        return problem(context, f.route.kind, f.problem, f.route.host, f.route.port, f.getMessage());
    }

    /** True if scanning the server's QR code again solves the problem. */
    public static boolean pairAgain(Problem problem) {
        switch (problem) {
        case CERTIFICATE_CHANGED: case CERTIFICATE_UNKNOWN: case ENCRYPTION_FAILED:
        case ENCRYPTION_NEEDED: case LOGIN_FAILED: case LOGIN_MISSING: case NOT_CONFIGURED:
        case RELAY_NO_ENCRYPTION:
            return true;
        default:
            return false;
        }
    }

    private static String problem(Context context, RouteKind kind, Problem problem,
                                  String host, int port, String detail) {
        switch (problem) {
        case NOT_CONFIGURED:
            return context.getString(R.string.conn_not_configured);
        case UNKNOWN_HOST:
            return context.getString(kind == RouteKind.TAILSCALE ? R.string.conn_tailscale_unknown
                                                                 : R.string.conn_unknown_host, host);
        case UNREACHABLE:
            switch (kind) {
            case TAILSCALE: return context.getString(R.string.conn_tailscale_silent);
            case INTERNET:  return context.getString(R.string.conn_internet_silent, host, port);
            case RELAY:     return context.getString(R.string.conn_relay_silent, host);
            default:        return context.getString(R.string.conn_home_silent, host, port);
            }
        case REFUSED:
            switch (kind) {
            case INTERNET:  return context.getString(R.string.conn_internet_silent, host, port);
            case RELAY:     return context.getString(R.string.conn_relay_not_running, host);
            default:        return context.getString(R.string.conn_not_running, port);
            }
        case CERTIFICATE_CHANGED:
            return context.getString(R.string.conn_certificate_changed);
        case CERTIFICATE_UNKNOWN:
            return context.getString(R.string.conn_certificate_unknown);
        case ENCRYPTION_FAILED:
        case RELAY_NO_ENCRYPTION:
            return context.getString(R.string.conn_encryption_failed);
        case ENCRYPTION_NEEDED:
            return context.getString(R.string.conn_encryption_needed);
        case LOGIN_FAILED:
            return context.getString(R.string.conn_login_failed);
        case LOGIN_MISSING:
            return context.getString(R.string.conn_login_missing);
        case NOT_ALLOWED:
            return context.getString(R.string.conn_not_allowed);
        case SERVER_FULL:
            return context.getString(R.string.conn_server_full);
        case CLOSED:
            return context.getString(R.string.conn_closed);
        case NO_ANSWER:
            return context.getString(R.string.conn_no_answer, host);
        case RELAY_NO_SERVER:
            return context.getString(R.string.conn_relay_no_server);
        case RELAY_IN_USE:
            return context.getString(R.string.conn_relay_in_use);
        case PAIRING_CLOSED:
            return context.getString(R.string.pair_code_closed);
        case PAIRING_WRONG_CODE:
            return context.getString(R.string.pair_code_wrong);
        case PAIRING_UNSUPPORTED:
            return context.getString(R.string.pair_code_unsupported);
        default:
            return context.getString(R.string.conn_other, detail == null ? problem.name() : detail);
        }
    }
}
