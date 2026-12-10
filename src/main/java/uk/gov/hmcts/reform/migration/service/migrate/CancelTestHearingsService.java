package uk.gov.hmcts.reform.migration.service.migrate;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.domain.hmc.HearingCancelRequestPayload;
import uk.gov.hmcts.reform.domain.hmc.HearingGetResponse;
import uk.gov.hmcts.reform.domain.hmc.HearingsUpdateResponse;
import uk.gov.hmcts.reform.domain.hmc.HmcStatus;
import uk.gov.hmcts.reform.migration.hmc.HmcHearingsApiService;
import uk.gov.hmcts.reform.migration.query.CancelTestHearingQuery;
import uk.gov.hmcts.reform.migration.repository.ElasticSearchRepository;
import uk.gov.hmcts.reform.migration.service.CaseMigrationProcessor;
import uk.gov.hmcts.reform.sscs.ccd.domain.Hearing;
import uk.gov.hmcts.reform.sscs.ccd.domain.HearingStatus;
import uk.gov.hmcts.reform.sscs.ccd.domain.SscsCaseData;
import uk.gov.hmcts.reform.sscs.ccd.domain.SscsCaseDetails;
import uk.gov.hmcts.reform.sscs.ccd.service.UpdateCcdCaseService.UpdateResult;
import uk.gov.hmcts.reform.sscs.reference.data.model.CancellationReason;

import java.util.Collections;
import java.util.List;

import static java.util.Objects.isNull;

@Service
@Slf4j
@ConditionalOnProperty(value = "migration.cancel-test-hearing.enabled", havingValue = "true")
public class CancelTestHearingsService extends CaseMigrationProcessor {

    static final String EVENT_ID = "migrateCase";
    static final String EVENT_SUMMARY = "Send cancellation request for test hearing";
    static final String EVENT_DESCRIPTION = "Send cancellation request for test hearing";
    private final ElasticSearchRepository repository;
    private final HmcHearingsApiService hmcHearingsApiService;
    private final CancelTestHearingQuery searchQuery;
    private final List<HmcStatus> statusesToCancel = List
        .of(HmcStatus.AWAITING_LISTING, HmcStatus.UPDATE_REQUESTED, HmcStatus.UPDATE_SUBMITTED);

    public CancelTestHearingsService(ElasticSearchRepository repository,
                                     HmcHearingsApiService hmcHearingsApiService,
                                     CancelTestHearingQuery searchQuery) {
        this.repository = repository;
        this.hmcHearingsApiService = hmcHearingsApiService;
        this.searchQuery = searchQuery;
    }

    @Override
    public List<SscsCaseDetails> fetchCasesToMigrate() {
        return repository.findCases(searchQuery, true);
    }

    @Override
    public UpdateResult migrate(CaseDetails caseDetails) {
        SscsCaseData sscsCaseData = convertToSscsCaseData(caseDetails.getData());
        List<Hearing> hearings = sscsCaseData.getHearings();

        if (hearings == null || hearings.isEmpty()) {
            throw new RuntimeException(String.format("No hearings found for case ID %s", caseDetails.getId()));
        }

        int updatedCount = 0;

        for (Hearing hearing : hearings) {
            if (hearing.getValue() == null || hearing.getValue().getHearingId() == null) {
                continue;
            }

            boolean isTestHearing = isNull(hearing.getValue().getHearingDate())
                && isNull(hearing.getValue().getTime())
                && isNull(hearing.getValue().getHearingStatus());

            if (!isTestHearing) {
                continue;
            }

            HearingGetResponse hearingResponse = hmcHearingsApiService
                .getHearingRequest(hearing.getValue().getHearingId());
            if (hearingResponse != null && hearingResponse.getRequestDetails() != null) {
                HmcStatus hmcStatus = hearingResponse.getRequestDetails().getStatus();

                if (statusesToCancel.contains(hmcStatus)) {
                    HearingCancelRequestPayload cancelRequestPayload = HearingCancelRequestPayload.builder()
                        .cancellationReasonCodes(Collections.singletonList(CancellationReason.OTHER))
                        .build();
                    HearingsUpdateResponse response = hmcHearingsApiService
                        .sendCancelHearingRequest(cancelRequestPayload, hearing.getValue().getHearingId());
                    log.info(
                        "Received Cancel Hearing Request Response for Case ID {}:\n{}",
                        caseDetails.getId(),
                        response
                    );
                    hearing.getValue().setHearingStatus(HearingStatus.CANCELLED);
                    updatedCount++;
                } else if (isNull(hearing.getValue().getHearingStatus())
                    && hmcStatus != null && hmcStatus.getHearingStatus() != null) {
                    hearing.getValue().setHearingStatus(hmcStatus.getHearingStatus());
                    updatedCount++;
                }
            }
        }

        if (updatedCount == 0) {
            throw new RuntimeException(
                String.format("No hearings were cancelled or updated for case ID %s", caseDetails.getId()));
        }

        caseDetails.getData().put("hearings", sscsCaseData.getHearings());
        return new UpdateResult(getEventSummary(), getEventDescription());
    }

    @Override
    public String getEventId() {
        return EVENT_ID;
    }

    @Override
    public String getEventDescription() {
        return EVENT_DESCRIPTION;
    }

    @Override
    public String getEventSummary() {
        return EVENT_SUMMARY;
    }
}
