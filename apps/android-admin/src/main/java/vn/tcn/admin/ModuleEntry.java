package vn.tcn.admin;

import java.util.List;

final class ModuleEntry {
    final String code;
    final String name;
    final List<FunctionEntry> functions;

    ModuleEntry(String code, String name, List<FunctionEntry> functions) {
        this.code = code;
        this.name = name;
        this.functions = functions;
    }
}
