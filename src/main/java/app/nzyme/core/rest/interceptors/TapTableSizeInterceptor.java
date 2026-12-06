package app.nzyme.core.rest.interceptors;

import java.util.stream.Collectors;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.PathSegment;
import app.nzyme.core.rest.server.NzymeHttpServer;
import jakarta.ws.rs.core.Response;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.util.MetricNames;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ReaderInterceptor;
import jakarta.ws.rs.ext.ReaderInterceptorContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;

public class TapTableSizeInterceptor implements ReaderInterceptor {

    private static final Logger LOG = LogManager.getLogger(TapTableSizeInterceptor.class);

    @Context
    private UriInfo uriInfo;

    private NzymeNode nzyme;

    public TapTableSizeInterceptor(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    @Override
    public Object aroundReadFrom(ReaderInterceptorContext context) throws IOException, WebApplicationException {
        // Without the parameters a path segment can carry, which would hide the path from this check.
        String path = uriInfo.getPathSegments().stream().map(PathSegment::getPath).collect(Collectors.joining("/"));
        boolean isTapReport = path.contains("api/taps/tables");

        if (isTapReport || context.getHeaders().containsKey(HttpHeaders.CONTENT_ENCODING)) {
            /*
             * A compressed body is decompressed by the time it gets here. The limit on the size of a request only
             * saw the compressed body, so the limit is applied again to what comes out of it. Reports of taps
             * arrive compressed.
             */
            int limit = NzymeHttpServer.maxPostSize(nzyme);

            byte[] body;
            try {
                body = context.getInputStream().readNBytes(limit + 1);
            } catch (IOException e) {
                // Not what it says it is. Nothing that sending it again would change.
                LOG.warn("Rejecting request with a body that cannot be decompressed: {}", e.getMessage());
                throw new WebApplicationException(Response.Status.BAD_REQUEST);
            }

            if (body.length > limit) {
                LOG.warn("Rejecting request with a body that is larger than <{}> bytes.", limit);
                throw new WebApplicationException(Response.Status.REQUEST_ENTITY_TOO_LARGE);
            }

            if (isTapReport) {
                nzyme.getMetrics().histogram(MetricNames.TAP_TABLE_REQUEST_SIZES).update(body.length);
                nzyme.getNodeManager().recordTapReportSize(body.length);
            }

            context.setInputStream(new ByteArrayInputStream(body));
        }

        return context.proceed();
    }

}
