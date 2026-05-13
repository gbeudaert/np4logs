package io.np4logs.importer.sigma.translator;

import io.np4logs.dsl.ast.common.SourcePosition;
import io.np4logs.dsl.ast.header.FieldDecl;
import io.np4logs.dsl.ast.header.FieldType;
import io.np4logs.dsl.ast.header.HeaderDecl;
import io.np4logs.dsl.diagnostic.Diagnostic;
import io.np4logs.dsl.diagnostic.DiagnosticCode;
import io.np4logs.importer.sigma.model.SigmaLogsource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Convertit une {@link SigmaLogsource} en {@link HeaderDecl} NP4Logs.
 * Le mapping est statique en Phase 1 ; les logsources non reconnues
 * produisent un header générique et un warning.
 */
final class LogsourceMapper {

    HeaderDecl map(SigmaLogsource logsource, List<Diagnostic> diagnostics) {
        String product  = logsource.product().orElse("");
        String service  = logsource.service().orElse("");
        String category = logsource.category().orElse("");

        if ("windows".equalsIgnoreCase(product) && "security".equalsIgnoreCase(service)) {
            return windowsSecurityEvent();
        }
        if ("linux".equalsIgnoreCase(product) && "auditd".equalsIgnoreCase(service)) {
            return linuxAuditEvent();
        }
        if ("webserver".equalsIgnoreCase(category)) {
            return webServerAccessLog();
        }

        diagnostics.add(Diagnostic.warning(
            DiagnosticCode.W_SIGMA_UNKNOWN_LOGSOURCE,
            "Unknown logsource (product='" + product + "', service='" + service
                + "', category='" + category + "') — using generic header",
            SourcePosition.UNKNOWN
        ));
        return unknownSource();
    }

    private HeaderDecl windowsSecurityEvent() {
        List<FieldDecl> fields = new ArrayList<>();
        fields.add(new FieldDecl("EventID",   new FieldType.Int(),      false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("IpAddress", new FieldType.Str(45),    false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("UserName",  new FieldType.Str(256),   false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("Computer",  new FieldType.Str(256),   false, SourcePosition.UNKNOWN));
        return new HeaderDecl("WindowsSecurityEvent",
            Optional.of("ocsf.authentication"), List.of(), List.copyOf(fields), SourcePosition.UNKNOWN);
    }

    private HeaderDecl linuxAuditEvent() {
        List<FieldDecl> fields = new ArrayList<>();
        fields.add(new FieldDecl("type",    new FieldType.Str(64),  false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("uid",     new FieldType.Int(),    false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("auid",    new FieldType.Int(),    false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("command", new FieldType.Str(512), false, SourcePosition.UNKNOWN));
        return new HeaderDecl("LinuxAuditEvent",
            Optional.empty(), List.of(), List.copyOf(fields), SourcePosition.UNKNOWN);
    }

    private HeaderDecl webServerAccessLog() {
        List<FieldDecl> fields = new ArrayList<>();
        fields.add(new FieldDecl("client_ip",   new FieldType.Str(45),   false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("method",      new FieldType.Str(16),   false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("uri",         new FieldType.Str(2048), false, SourcePosition.UNKNOWN));
        fields.add(new FieldDecl("status_code", new FieldType.Int(),     false, SourcePosition.UNKNOWN));
        return new HeaderDecl("WebServerAccessLog",
            Optional.empty(), List.of(), List.copyOf(fields), SourcePosition.UNKNOWN);
    }

    private HeaderDecl unknownSource() {
        List<FieldDecl> fields = List.of(
            new FieldDecl("raw", new FieldType.Str(4096), false, SourcePosition.UNKNOWN)
        );
        return new HeaderDecl("UnknownSource", Optional.empty(), List.of(), fields, SourcePosition.UNKNOWN);
    }
}
