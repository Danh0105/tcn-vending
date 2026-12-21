package tcn.protocol;

/** The Common stock service command. Slot numbers are logical, not motor bus addresses. */
public final class TcnMotorCommand {
    private TcnMotorCommand() {}

    public static boolean supportsTest(String firmware) {
        if (firmware == null || !firmware.matches("[0-9]{5}(\\.[0-9]+)+")) return false;
        String numeric = firmware.replace(".", "");
        try {
            long version = Long.parseLong(numeric);
            return !numeric.startsWith("16055") || version > 1605522L;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    public static Frame test(int slot) {
        if (slot < 1 || slot >= 1000) throw new IllegalArgumentException("Invalid Common slot");
        return Frame.build("|P|96|" + slot + "|");
    }
}
