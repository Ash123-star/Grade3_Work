package cn.workpanel.module.organization.application;

import java.util.Map;

/** Renders the exact same locked draft snapshot into DOCX and PDF. */
public interface ContractDocumentGenerator {
    GeneratedDocuments generate(Map<String, Object> draft);

    default GeneratedDocuments generate(Map<String, Object> draft, byte[] templateBytes) {
        return generate(draft);
    }

    record GeneratedDocuments(byte[] docx, byte[] pdf) { }
}
