package org.ohia.facade.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the payer stub's data comes from (UC07 interaction 2). Bound from {@code facade.payer}.
 *
 * @param dataBaseUrl    base URL that serves raw files of the data repository
 * @param dataRef        the pinned commit of the data repository (never a moving branch)
 * @param questionnaire  path of the DTR Questionnaire that states the documentation requirement
 * @param sampleBundle   path of the Bundle that holds the sample prior-authorization request and what it references
 * @param samplePayloads the sample request's supporting documents: ARex content-entry id to file path
 * @param ctdhpQuestionnaire path of the second plan's Questionnaire (Connecticut HUSKY dental, UC03 interaction 3)
 * @param ctdhpSampleBundle  path of the Bundle that holds that plan's sample request
 * @param ctdhpSamplePayloads that request's supporting documents: ARex content-entry id to file path
 */
@ConfigurationProperties(prefix = "facade.payer")
public record PayerProperties(String dataBaseUrl, String dataRef, String questionnaire, String sampleBundle, Map<String, String> samplePayloads,
        String ctdhpQuestionnaire, String ctdhpSampleBundle, Map<String, String> ctdhpSamplePayloads) {

    public PayerProperties {
        samplePayloads = samplePayloads == null ? Map.of() : Map.copyOf(samplePayloads);
        ctdhpSamplePayloads = ctdhpSamplePayloads == null ? Map.of() : Map.copyOf(ctdhpSamplePayloads);
    }
}
