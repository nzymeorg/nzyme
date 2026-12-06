package app.nzyme.core.rest;

import org.glassfish.grizzly.filterchain.BaseFilter;
import org.glassfish.grizzly.filterchain.FilterChainBuilder;
import org.glassfish.grizzly.filterchain.FilterChainContext;
import org.glassfish.grizzly.filterchain.NextAction;
import org.glassfish.grizzly.http.HttpPacket;
import org.glassfish.grizzly.http.HttpResponsePacket;
import org.glassfish.grizzly.http.server.AddOn;
import org.glassfish.grizzly.http.server.HttpServerFilter;
import org.glassfish.grizzly.http.server.NetworkListener;

import java.io.IOException;

/*
 * The web server answers some requests itself, like one that is larger than it accepts. Those answers never reach
 * NodeHeaderFilter and are marked here, or a tap would not take them as the answer of a node.
 */
public class NodeHeaderAddOn implements AddOn {

    @Override
    public void setup(NetworkListener listener, FilterChainBuilder builder) {
        int server = builder.indexOfType(HttpServerFilter.class);
        if (server < 0) {
            return;
        }

        builder.add(server, new BaseFilter() {
            @Override
            public NextAction handleWrite(FilterChainContext context) throws IOException {
                if (context.getMessage() instanceof HttpPacket packet
                        && packet.getHttpHeader() instanceof HttpResponsePacket response
                        && !response.isCommitted()) {
                    response.setHeader(NodeHeaderFilter.HEADER, "true");
                }

                return context.getInvokeAction();
            }
        });
    }

}
