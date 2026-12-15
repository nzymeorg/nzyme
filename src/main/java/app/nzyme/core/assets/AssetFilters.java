package app.nzyme.core.assets;

import app.nzyme.core.assets.recognition.RecognitionFilterSql;
import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import static app.nzyme.core.util.filters.FilterSql.*;

public class AssetFilters implements SqlFilterProvider {

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "mac":
                return GeneratedSql.create(macAddressMatch(bindId, "a.mac", operator), "");
            case "tag":
                return GeneratedSql.create(assetTagMatch(bindId, "a.mac", operator), "");
            case "hostname":
                return GeneratedSql.create("", anyStringMatch(bindId, "h.hostname", operator));
            case "ip_address":
                return GeneratedSql.create("", anyIpAddressMatch(bindId, "i.address", operator));
            case "device":
                return GeneratedSql.create(RecognitionFilterSql.device(bindId, "a", operator), "");
            case "device_category":
                return GeneratedSql.create(RecognitionFilterSql.category(bindId, "a", operator), "");
            case "device_vendor":
                return GeneratedSql.create(RecognitionFilterSql.vendor(bindId, "a", operator), "");
            case "is_vampire":
                return GeneratedSql.create(RecognitionFilterSql.vampire(bindId, "a", operator), "");
            case "has_conflicting_devices":
                return GeneratedSql.create(RecognitionFilterSql.conflicting(bindId, "a", operator), "");
            case "mdns_service":
                return GeneratedSql.create(AssetMdnsFilterSql.service(bindId, "a", operator), "");
            case "mdns_instance":
                return GeneratedSql.create(AssetMdnsFilterSql.instance(bindId, "a", operator), "");
            case "mdns_txt":
                return GeneratedSql.create(AssetMdnsFilterSql.txt(bindId, "a", operator), "");
            case "is_active":
                return GeneratedSql.create(booleanMatch(bindId, AssetManager.ACTIVE_CONDITION, operator), "");
            default:
                throw new RuntimeException("Unknown field name [" + fieldName + "].");
        }    }

}
