package app.nzyme.core.rest;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;

/*
 * Marks every answer as the answer of a node. A tap acts on the status code it gets for a report: it deletes the
 * report, or everything it holds. What a proxy or a captive portal answers in place of a node must not do that.
 */
@Provider
public class NodeHeaderFilter implements ContainerResponseFilter {

    public static final String HEADER = "X-Nzyme-Node";

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) {
        response.getHeaders().putSingle(HEADER, "true");
    }

}
