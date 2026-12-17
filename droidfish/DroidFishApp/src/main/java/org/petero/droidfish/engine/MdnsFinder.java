package org.petero.droidfish.engine;

import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;

/** Finds a chess server on the local network by the name it announces (mDNS). */
public final class MdnsFinder implements ServerLink.Finder {
    private static final String TAG = "MdnsFinder";
    private static final String SERVICE_TYPE = "_chess-uci._tcp.";

    private final Context context;

    public MdnsFinder(Context context) {
        this.context = context;
    }

    @Override
    public InetSocketAddress find(final String serviceName, long timeoutMs) {
        final NsdManager nsdManager = (NsdManager)context.getSystemService(Context.NSD_SERVICE);
        if (nsdManager == null) {
            Log.w(TAG, "NsdManager not available");
            return null;
        }

        final InetSocketAddress[] found = {null};
        final CountDownLatch latch = new CountDownLatch(1);
        // Only one resolve is started (onServiceFound may fire several times for
        // the same service). A ResolveListener can't be reused while in use, and
        // before API 34 overlapping resolves fail with FAILURE_ALREADY_ACTIVE.
        final AtomicBoolean resolveStarted = new AtomicBoolean(false);

        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String regType) {
                Log.d(TAG, "Discovery started");
            }

            @Override
            public void onServiceFound(NsdServiceInfo service) {
                Log.d(TAG, "Found: " + service.getServiceName());
                if (!service.getServiceName().equals(serviceName)
                        || !resolveStarted.compareAndSet(false, true))
                    return;
                try {
                    nsdManager.resolveService(service, new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                            Log.w(TAG, "Resolve failed: " + errorCode);
                            latch.countDown();
                        }

                        @Override
                        public void onServiceResolved(NsdServiceInfo serviceInfo) {
                            if (serviceInfo.getHost() != null && serviceInfo.getPort() > 0)
                                found[0] = new InetSocketAddress(serviceInfo.getHost(),
                                                                 serviceInfo.getPort());
                            latch.countDown();
                        }
                    });
                } catch (IllegalArgumentException e) {
                    Log.w(TAG, "Resolve error: " + e.getMessage());
                    latch.countDown();
                }
            }

            @Override
            public void onServiceLost(NsdServiceInfo service) {}

            @Override
            public void onDiscoveryStopped(String serviceType) {
                Log.d(TAG, "Discovery stopped");
            }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                Log.w(TAG, "Start of discovery failed: " + errorCode);
                latch.countDown();
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                Log.w(TAG, "Stop of discovery failed: " + errorCode);
            }
        };

        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener);
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS))
                return null;
            return found[0];
        } catch (IllegalArgumentException | SecurityException e) {
            Log.w(TAG, "Discovery error: " + e.getMessage());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            try {
                nsdManager.stopServiceDiscovery(listener);
            } catch (IllegalArgumentException ignore) {
                // Listener not registered or already stopped
            }
        }
    }
}
