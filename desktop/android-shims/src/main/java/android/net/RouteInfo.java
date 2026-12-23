package android.net;

import java.net.InetAddress;

/** Desktop Android runtime leaf: minimal RouteInfo surface for gateway discovery. */
public class RouteInfo {
    private final InetAddress gateway;
    private final boolean defaultRoute;

    public RouteInfo(InetAddress gateway, boolean defaultRoute) {
        this.gateway = gateway;
        this.defaultRoute = defaultRoute;
    }

    public InetAddress getGateway() {
        return gateway;
    }

    public boolean isDefaultRoute() {
        return defaultRoute;
    }
}
