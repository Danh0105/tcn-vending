package tcn.protocol;

import java.util.Collections;
import java.util.List;

/** Conservative schema for Common cash diagnostics. The original checksum-validated frame is retained. */
public final class CommonCashResponse {
    public final Response response;
    public final String decimalPoint;
    public final String scaleFactor;
    public final String reportedAmount;
    public final String productionInfo;
    public final List<String> denominationFields;
    public final int parameterId;
    public final String parameterValue;

    private CommonCashResponse(Response response, int offset, int parameterId, String parameterValue) {
        this.response = response;
        this.parameterId = parameterId;
        this.parameterValue = parameterValue;
        decimalPoint = offset == 0 ? null : response.field(offset);
        scaleFactor = offset == 0 ? null : response.field(offset + 1);
        reportedAmount = offset == 0 ? null : response.field(offset + 2);
        productionInfo = offset == 0 ? null : response.field(offset + 3);
        denominationFields = offset == 0 ? Collections.<String>emptyList()
                : response.frame.fields.subList(offset + 4, response.frame.fields.size());
    }

    public static CommonCashResponse decode(Response response) {
        int fields = response.frame.fields.size();
        switch (response.kind) {
            case BILL_INFO: return fields >= 12 ? new CommonCashResponse(response, 2, -1, null) : null;
            case COIN_INFO: return fields >= 7 ? new CommonCashResponse(response, 1, -1, null) : null;
            case CONFIG_INFO:
                String id = response.field(1);
                String value = response.field(2);
                if (id == null || !id.matches("[1-9][0-9]{0,2}") || value == null) return null;
                return new CommonCashResponse(response, 0, Integer.parseInt(id), value);
            case BILL_INPUT: case BALANCE:
                return CashPaymentAdapter.decode(response) == null ? null : new CommonCashResponse(response, 0, -1, null);
            case MACHINE_STATE:
                return response.machineStateSubtype() >= 0 ? new CommonCashResponse(response, 0, -1, null) : null;
            default: return null;
        }
    }

    public boolean confirmedStockParameterMapping() {
        return parameterId == 3 || parameterId == 28;
    }
}
