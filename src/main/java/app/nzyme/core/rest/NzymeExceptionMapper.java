/*
 * This file is part of Nzyme.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the Server Side Public License, version 1,
 * as published by MongoDB, Inc.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * Server Side Public License for more details.
 *
 * You should have received a copy of the Server Side Public License
 * along with this program. If not, see
 * <http://www.mongodb.com/licensing/server-side-public-license>.
 */

package app.nzyme.core.rest;

import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.taps.intake.StorageErrors;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.glassfish.jersey.server.ParamException;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.ValueInstantiationException;

import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.ZipException;

@Provider
public class NzymeExceptionMapper implements ExceptionMapper<Throwable> {

    private static final Logger LOG = LogManager.getLogger(NzymeExceptionMapper.class);

    // What PostgreSQL reports for a value it cannot read as a regular expression, or as the type it is cast to, for
    // a time it cannot hold, and for text with a zero byte. Such values come from the request, like the regular
    // expression or the address of a filter, the time range, or a key in the path.
    private static final Set<String> INVALID_VALUE_SQL_STATES = Set.of("2201B", "22P02", "22008", "22021");

    private static final int TOO_MUCH_DATA = 422;

    private static final int DATABASE_RETRY_AFTER_SECONDS = 10;
    private static final int DATABASE_RETRY_AFTER_SPREAD_SECONDS = 10;

    @Override
    public Response toResponse(Throwable t) {
        if (t instanceof NotFoundException) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // A request that was refused on purpose, like a tap report that is too large.
        if (t instanceof WebApplicationException refused && refused.getResponse().getStatus() >= 400
                && refused.getResponse().getStatus() < 500) {
            return refused.getResponse();
        }

        if (t instanceof ParamException || t instanceof IllegalArgumentException) {
            LOG.debug(t);
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (causedByInvalidValue(t)) {
            LOG.debug(t);
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (t instanceof TooMuchDataException) {
            return Response.status(TOO_MUCH_DATA).build();
        }

        // AutoValue JSON creation error. Swallow but also log because this is likely a programming problem.
        if (t instanceof ValueInstantiationException) {
            LOG.error(t);
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        // A body that is not the JSON the resource expects, or not compressed the way it says.
        if (t instanceof JacksonException || t instanceof ZipException) {
            LOG.debug(t);
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        // Taps keep a report they got this answer for and send it again. They discard one that keeps failing with 500.
        if (StorageErrors.willPass(t)) {
            LOG.warn("Database is not available while handling REST call.", t);
            return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                    // Spread out, so that the taps of a database that was away do not come back together.
                    .header(HttpHeaders.RETRY_AFTER, DATABASE_RETRY_AFTER_SECONDS
                            + ThreadLocalRandom.current().nextInt(DATABASE_RETRY_AFTER_SPREAD_SECONDS))
                    .build();
        }

        LOG.error("Error while handling REST call.", t);
        return Response.serverError().build();
    }

    private static boolean causedByInvalidValue(Throwable t) {
        for (Throwable cause = t; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof SQLException) {
                String state = ((SQLException) cause).getSQLState();
                if (state != null && INVALID_VALUE_SQL_STATES.contains(state)) {
                    return true;
                }
            }
        }

        return false;
    }

}