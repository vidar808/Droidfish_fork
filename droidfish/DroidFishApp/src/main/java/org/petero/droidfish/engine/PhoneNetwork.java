package org.petero.droidfish.engine;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/** The networks this device is on, as far as the app can see them without asking
 *  for a permission. Used to explain why a server cannot be reached. */
public final class PhoneNetwork {
    static final class Address {
        final InetAddress ip;
        final int prefix;
        /** On a VPN interface: all Android VPNs, Tailscale included, are called tun. */
        final boolean vpn;

        Address(InetAddress ip, int prefix, boolean vpn) {
            this.ip = ip;
            this.prefix = prefix;
            this.vpn = vpn;
        }
    }

    private final List<Address> addresses;

    PhoneNetwork(List<Address> addresses) {
        this.addresses = addresses;
    }

    public static PhoneNetwork current() {
        List<Address> addresses = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback())
                    continue;
                for (InterfaceAddress a : ni.getInterfaceAddresses())
                    if (a.getAddress() != null)
                        addresses.add(new Address(a.getAddress(), a.getNetworkPrefixLength(),
                                                  ni.getName().startsWith("tun")));
            }
        } catch (SocketException | RuntimeException ignore) {
            return new PhoneNetwork(null); // Unknown
        }
        return new PhoneNetwork(Collections.unmodifiableList(addresses));
    }

    /** True if the device is certainly not connected to any network. */
    public boolean offline() {
        if (addresses == null)
            return false;
        for (Address a : addresses)
            if (!a.ip.isLinkLocalAddress())
                return false;
        return true;
    }

    /** True unless the device is certainly on another network than "server",
     *  a private address. */
    boolean mayReachHome(InetAddress server) {
        if (addresses == null || server.isLoopbackAddress() || !(server instanceof Inet4Address))
            return true;
        for (Address a : addresses)
            if (!a.vpn && a.ip instanceof Inet4Address && sameSubnet(a, server))
                return true;
        return false;
    }

    private static boolean sameSubnet(Address own, InetAddress other) {
        // Some devices give no usable prefix. Home networks have 24 bits.
        int prefix = own.prefix >= 8 && own.prefix <= 30 ? own.prefix : 24;
        int mask = -1 << (32 - prefix);
        return (toInt(own.ip) & mask) == (toInt(other) & mask);
    }

    private static int toInt(InetAddress ip) {
        int value = 0;
        for (byte b : ip.getAddress())
            value = value << 8 | b & 0xff;
        return value;
    }

    /** True unless Tailscale is certainly off on this device. */
    boolean tailscaleMayBeOn() {
        if (addresses == null)
            return true;
        for (Address a : addresses) {
            if (!a.vpn)
                continue; // Some mobile networks also use 100.64.0.0/10
            byte[] ip = a.ip.getAddress();
            if (a.ip instanceof Inet4Address && ip[0] == 100 && (ip[1] & 0xc0) == 64)
                return true;
            if (a.ip instanceof Inet6Address && (ip[0] & 0xff) == 0xfd && ip[1] == 0x7a &&
                    ip[2] == 0x11 && ip[3] == 0x5c)
                return true; // fd7a:115c:a1e0::/48
        }
        return false;
    }
}
