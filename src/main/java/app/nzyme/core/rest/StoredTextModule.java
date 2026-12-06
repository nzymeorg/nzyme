package app.nzyme.core.rest;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.KeyDeserializer;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.deser.std.StdScalarDeserializer;
import tools.jackson.databind.module.SimpleModule;

/*
 * PostgreSQL stores no NUL character in a text, and a request with one in any field fails as a whole. Tap reports
 * carry text from the network, where anyone can put one into a host name to have a report refused. They are removed
 * from every text that is read from a request.
 */
public class StoredTextModule extends SimpleModule {

    public StoredTextModule() {
        addDeserializer(String.class, new StdScalarDeserializer<>(String.class) {
            @Override
            public String deserialize(JsonParser parser, DeserializationContext context) {
                return withoutNul(StringDeserializer.instance.deserialize(parser, context));
            }
        });

        addKeyDeserializer(String.class, new KeyDeserializer() {
            @Override
            public Object deserializeKey(String key, DeserializationContext context) {
                return withoutNul(key);
            }
        });
    }

    public static String withoutNul(String text) {
        return text == null || text.indexOf('\0') < 0 ? text : text.replace("\0", "");
    }

}
