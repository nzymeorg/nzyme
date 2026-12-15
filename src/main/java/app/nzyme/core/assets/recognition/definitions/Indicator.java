package app.nzyme.core.assets.recognition.definitions;

import app.nzyme.core.ethernet.l4.tcp.TcpSignature;
import jakarta.annotation.Nullable;

import java.util.List;

public record Indicator(String id,
                        Observable observable,
                        MatchType match,
                        List<String> values,
                        int weight,
                        boolean required,
                        @Nullable String description) {

    @Nullable
    public String matching(String evidence) {
        for (String value : values) {
            if (observable == Observable.TCP_STACK && match == MatchType.EQUALS
                    ? TcpSignature.sameStack(value, evidence) : match.matches(value, evidence)) {
                return value;
            }
        }

        return null;
    }

}
