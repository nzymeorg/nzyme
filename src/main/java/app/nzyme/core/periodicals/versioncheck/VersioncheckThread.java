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

package app.nzyme.core.periodicals.versioncheck;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.distributed.NodeRegistryKeys;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.datatype.joda.JodaModule;
import com.google.common.net.HttpHeaders;
import app.nzyme.core.Version;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.util.Wall;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class VersioncheckThread extends Periodical {

    private static final Logger LOG = LogManager.getLogger(VersioncheckThread.class);

    private static final String DEFAULT_VERSIONCHECK_API = "https://versionchecks.nzyme.org/check";

    private static final String USER_AGENT = String.format(Locale.ENGLISH, "nzyme (%s, %s, %s, %s)",
            System.getProperty("java.vendor"), System.getProperty("java.version"),
            System.getProperty("os.name"), System.getProperty("os.version"));

    private final OkHttpClient httpClient;
    private final Version version;
    private final NzymeNode nzyme;
    private final ObjectMapper om;

    public VersioncheckThread(Version version, NzymeNode nzyme) {
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build();

        this.version = version;
        this.nzyme = nzyme;

        this.om = JsonMapper.builder()
                .addModule(new JodaModule())
                .disable(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    @Override
    protected void execute() {
        LOG.info("Starting to check for most recent Nzyme version.");

        HttpUrl url;
        if (nzyme.getConfiguration().versioncheckUri().isEmpty()) {
            url = HttpUrl.parse(DEFAULT_VERSIONCHECK_API);
        } else {
            url = HttpUrl.parse(nzyme.getConfiguration().versioncheckUri().get());
        }

        try {
            Request request = new Request.Builder()
                    .get()
                    .url(url.newBuilder()
                            .addQueryParameter("version", version.getShortVersionString())
                            .build())
                    .addHeader(HttpHeaders.USER_AGENT, USER_AGENT)
                    .build();

            Response response = httpClient.newCall(request).execute();

            if (!response.isSuccessful()) {
               LOG.error("Could not check for newest Nzyme version. Expected HTTP <200> but " +
                       "received HTTP <{}>.", response.code());
               return;
            }

            if (response.body() != null) {
                String responseString = response.body().string();
                VersionResponse versionResponse = om.readValue(responseString, VersionResponse.class);

                if (versionResponse.getVersion().greaterThan(version.getVersion())) {
                    String text = "You are running an outdated version of Nzyme: v"
                            + version.getVersionString() + ". The currently available stable version is v"
                            + versionResponse.getFullVersionString() + " (released at " +
                            versionResponse.releasedAt + ").";
                    LOG.info("\n{}", Wall.build("WARNING! OUTDATED VERSION!", text));

                    nzyme.getDatabaseCoreRegistry().setValue(NodeRegistryKeys.VERSIONCHECK_STATUS.key(), "true");
                } else {
                    nzyme.getDatabaseCoreRegistry().setValue(NodeRegistryKeys.VERSIONCHECK_STATUS.key(), "false");
                }

                LOG.info("Successfully completed version check. Everything seems up to date.");
            } else {
                LOG.error("Could not check for newest Nzyme version. Received empty response. Please consult the README.");
            }
        } catch(Exception e) {
            LOG.error("Could not check for newest Nzyme version. Please consult the README.", e);
        }
    }

    @Override
    public String getName() {
        return "VersioncheckThread";
    }

}
