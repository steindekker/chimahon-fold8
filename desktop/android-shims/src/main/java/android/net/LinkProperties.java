package android.net;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Collections;
import java.util.List;

/** Desktop Android runtime leaf: minimal LinkProperties surface for gateway discovery. */
public class LinkProperties {
    public List<RouteInfo> getRoutes() {
        return Collections.emptyList();
    }

    public Inet4Address getDhcpServerAddress() {
        return null;
    }

    public List<InetAddress> getDnsServers() {
        return Collections.emptyList();
    }
}
