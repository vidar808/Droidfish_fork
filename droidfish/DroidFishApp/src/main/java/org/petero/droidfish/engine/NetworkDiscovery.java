/*
    DroidFish - An Android chess program.
    Copyright (C) 2024  Peter Österlund, peterosterlund2@gmail.com

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package org.petero.droidfish.engine;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Discovers chess-uci-server instances on the local network via mDNS/DNS-SD.
 *
 * Uses Android's NsdManager to find services of type "_chess-uci._tcp".
 * Each discovered service represents a UCI engine available on the network.
 */
public class NetworkDiscovery {
    private static final String TAG = "NetworkDiscovery";
    /** What chess servers announce themselves as. Tests look for a type of their
     *  own, so that servers on the network of the test device take no part. */
    public static volatile String serviceType = "_chess-uci._tcp.";

    private final NsdManager nsdManager;
    private final CopyOnWriteArrayList<DiscoveredEngine> engines = new CopyOnWriteArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private DiscoveryListener listener;
    private NsdManager.DiscoveryListener nsdListener;
    private boolean discovering = false;

    /** Service names found and queued/resolved, to avoid resolving duplicates
     *  (onServiceFound can fire several times for one service, e.g. per interface). */
    private final Set<String> knownNames = Collections.newSetFromMap(
            new ConcurrentHashMap<String, Boolean>());
    /** Before API 34 only one resolve may be active at a time (FAILURE_ALREADY_ACTIVE),
     *  so resolves are queued. Guarded by resolveQueue. */
    private final ArrayDeque<NsdServiceInfo> resolveQueue = new ArrayDeque<>();
    private boolean resolveActive = false;

    /** Represents a discovered engine on the network. */
    public static class DiscoveredEngine {
        public final String name;
        public final String host;
        public final int port;
        public final boolean tls;
        public final boolean auth;

        public DiscoveredEngine(String name, String host, int port, boolean tls, boolean auth) {
            this.name = name;
            this.host = host;
            this.port = port;
            this.tls = tls;
            this.auth = auth;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append(name).append(" (").append(host).append(":").append(port).append(")");
            if (tls) sb.append(" [TLS]");
            if (auth) sb.append(" [AUTH]");
            return sb.toString();
        }
    }

    /** Callback interface for discovery events. */
    public interface DiscoveryListener {
        void onEngineFound(DiscoveredEngine engine);
        void onEngineRemoved(String serviceName);
        void onDiscoveryError(String message);
    }

    public NetworkDiscovery(Context context) {
        nsdManager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
    }

    /** Start discovering chess-uci-server services on the local network. */
    public void startDiscovery(DiscoveryListener listener) {
        if (discovering) {
            stopDiscovery();
        }
        this.listener = listener;
        engines.clear();
        knownNames.clear();
        synchronized (resolveQueue) {
            resolveQueue.clear();
        }

        nsdListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String serviceType) {
                Log.d(TAG, "Discovery started for " + serviceType);
            }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                Log.d(TAG, "Service found: " + serviceInfo.getServiceName());
                if (!knownNames.add(serviceInfo.getServiceName()))
                    return;
                // Resolve to get host/port
                enqueueResolve(serviceInfo);
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {
                String name = serviceInfo.getServiceName();
                Log.d(TAG, "Service lost: " + name);
                knownNames.remove(name);
                synchronized (engines) {
                    // Not removeIf(): CopyOnWriteArrayList.removeIf requires API 24
                    for (DiscoveredEngine e : engines)
                        if (e.name.equals(name))
                            engines.remove(e);
                }
                mainHandler.post(() -> {
                    if (NetworkDiscovery.this.listener != null)
                        NetworkDiscovery.this.listener.onEngineRemoved(name);
                });
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
                Log.d(TAG, "Discovery stopped for " + serviceType);
            }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                Log.e(TAG, "Start discovery failed: error=" + errorCode);
                discovering = false;
                mainHandler.post(() -> {
                    if (NetworkDiscovery.this.listener != null)
                        NetworkDiscovery.this.listener.onDiscoveryError(
                                "Discovery failed (error " + errorCode + ")");
                });
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                Log.e(TAG, "Stop discovery failed: error=" + errorCode);
            }
        };

        nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, nsdListener);
        discovering = true;
    }

    private static boolean serializeResolves() {
        return Build.VERSION.SDK_INT < 34;
    }

    /** Resolve a service, queueing it if another resolve is active (pre API 34). */
    private void enqueueResolve(NsdServiceInfo serviceInfo) {
        if (serializeResolves()) {
            synchronized (resolveQueue) {
                if (resolveActive) {
                    resolveQueue.add(serviceInfo);
                    return;
                }
                resolveActive = true;
            }
        }
        startResolve(serviceInfo);
    }

    /** Called when a resolve finishes; starts the next queued resolve, if any. */
    private void resolveFinished() {
        if (!serializeResolves())
            return;
        NsdServiceInfo next;
        synchronized (resolveQueue) {
            next = resolveQueue.poll();
            if (next == null) {
                resolveActive = false;
                return;
            }
        }
        startResolve(next);
    }

    /** Start resolving a service. A new ResolveListener is used for each call,
     *  since a listener can't be reused while a resolve is in progress. */
    private void startResolve(NsdServiceInfo serviceInfo) {
        try {
            nsdManager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    Log.w(TAG, "Resolve failed for " + serviceInfo.getServiceName()
                            + " error=" + errorCode);
                    // Allow a retry if the service is reported again
                    knownNames.remove(serviceInfo.getServiceName());
                    resolveFinished();
                }

                @Override
                public void onServiceResolved(NsdServiceInfo info) {
                    try {
                        addResolved(info);
                    } finally {
                        resolveFinished();
                    }
                }
            });
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "resolveService: " + e.getMessage());
            knownNames.remove(serviceInfo.getServiceName());
            resolveFinished();
        }
    }

    private void addResolved(NsdServiceInfo info) {
        String name = info.getServiceName();
        InetAddress addr = info.getHost();
        if (addr == null)
            return;
        String host = addr.getHostAddress();
        int port = info.getPort();

        // Read TXT record attributes
        Map<String, byte[]> attrs = info.getAttributes();
        boolean tls = "true".equals(getAttr(attrs, "tls"));
        boolean auth = "true".equals(getAttr(attrs, "auth"));

        DiscoveredEngine engine = new DiscoveredEngine(name, host, port, tls, auth);
        synchronized (engines) {
            for (DiscoveredEngine e : engines) {
                if (e.name.equals(name) || (e.host.equals(host) && e.port == port))
                    return; // Duplicate
            }
            engines.add(engine);
        }

        mainHandler.post(() -> {
            if (listener != null)
                listener.onEngineFound(engine);
        });
    }

    /** Stop discovering services. */
    public void stopDiscovery() {
        synchronized (resolveQueue) {
            resolveQueue.clear();
        }
        if (discovering && nsdListener != null) {
            try {
                nsdManager.stopServiceDiscovery(nsdListener);
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "stopDiscovery: " + e.getMessage());
            }
            discovering = false;
        }
    }

    /** Get all currently discovered engines. */
    public List<DiscoveredEngine> getDiscoveredEngines() {
        return new ArrayList<>(engines);
    }

    /** Check if discovery is currently active. */
    public boolean isDiscovering() {
        return discovering;
    }

    private static String getAttr(Map<String, byte[]> attrs, String key) {
        if (attrs == null) return "";
        byte[] val = attrs.get(key);
        if (val == null) return "";
        return new String(val);
    }
}
