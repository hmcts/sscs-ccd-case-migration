package uk.gov.hmcts.reform.migration.service.migrate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.domain.hmc.HearingCancelRequestPayload;
import uk.gov.hmcts.reform.domain.hmc.HearingGetResponse;
import uk.gov.hmcts.reform.domain.hmc.HearingsUpdateResponse;
import uk.gov.hmcts.reform.domain.hmc.HmcStatus;
import uk.gov.hmcts.reform.domain.hmc.RequestDetails;
import uk.gov.hmcts.reform.migration.hmc.HmcHearingsApiService;
import uk.gov.hmcts.reform.migration.query.CancelTestHearingQuery;
import uk.gov.hmcts.reform.migration.repository.ElasticSearchRepository;
import uk.gov.hmcts.reform.sscs.ccd.domain.Hearing;
import uk.gov.hmcts.reform.sscs.ccd.domain.HearingDetails;
import uk.gov.hmcts.reform.sscs.ccd.domain.HearingStatus;
import uk.gov.hmcts.reform.sscs.ccd.domain.SscsCaseData;
import uk.gov.hmcts.reform.sscs.ccd.domain.SscsCaseDetails;
import uk.gov.hmcts.reform.sscs.ccd.service.UpdateCcdCaseService.UpdateResult;
import uk.gov.hmcts.reform.sscs.reference.data.model.CancellationReason;

import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.migration.service.migrate.CancelTestHearingsService.EVENT_DESCRIPTION;
import static uk.gov.hmcts.reform.migration.service.migrate.CancelTestHearingsService.EVENT_ID;
import static uk.gov.hmcts.reform.migration.service.migrate.CancelTestHearingsService.EVENT_SUMMARY;
import static uk.gov.hmcts.reform.sscs.ccd.util.CaseDataUtils.buildCaseData;
import static uk.gov.hmcts.reform.sscs.ccd.util.CaseDataUtils.buildCaseDataMap;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class CancelTestHearingsServiceTest {

    @Mock
    private ElasticSearchRepository repository;

    @Mock
    private HmcHearingsApiService hmcHearingsApiService;

    @Mock
    private CancelTestHearingQuery searchQuery;

    private CancelTestHearingsService cancelTestHearingsService;

    @BeforeEach
    public void setUp() {
        cancelTestHearingsService = new CancelTestHearingsService(repository, hmcHearingsApiService, searchQuery);
    }

    @Test
    void shouldFetchCasesToMigrate() {
        List<SscsCaseDetails> cases = List.of(SscsCaseDetails.builder().id(1L).build());
        when(repository.findCases(searchQuery, true)).thenReturn(cases);

        List<SscsCaseDetails> result = cancelTestHearingsService.fetchCasesToMigrate();

        assertThat(result).isEqualTo(cases);
        verify(repository).findCases(searchQuery, true);
    }

    @ParameterizedTest
    @EnumSource(value = HmcStatus.class, names = {"AWAITING_LISTING", "UPDATE_REQUESTED", "UPDATE_SUBMITTED"})
    void testCancelHearingsServiceShouldSendCancelRequestWhenStatusInStatusesToCancel(HmcStatus hmcStatus) {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing testHearing = Hearing.builder()
            .value(HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(testHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        HearingGetResponse hearingGetResponse = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(hearingGetResponse.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(hmcStatus).build());
        when(hmcHearingsApiService.getHearingRequest("1")).thenReturn(hearingGetResponse);
        when(hmcHearingsApiService.sendCancelHearingRequest(any(), eq("1")))
            .thenReturn(HearingsUpdateResponse.builder().build());

        UpdateResult response = cancelTestHearingsService.migrate(caseDetails);

        ArgumentCaptor<HearingCancelRequestPayload> captor = ArgumentCaptor.forClass(HearingCancelRequestPayload.class);
        verify(hmcHearingsApiService, times(1)).sendCancelHearingRequest(captor.capture(), eq("1"));
        assertThat(captor.getValue().getCancellationReasonCodes()).isEqualTo(List.of(CancellationReason.OTHER));
        List<Hearing> updatedHearings = (List<Hearing>) caseDetails.getData().get("hearings");
        assertThat(updatedHearings.get(0).getValue().getHearingStatus()).isEqualTo(HearingStatus.CANCELLED);
        assertThat(response.description()).isEqualTo(EVENT_DESCRIPTION);
        assertThat(response.summary()).isEqualTo(EVENT_SUMMARY);
    }

    @Test
    void testCancelHearingsServiceShouldUpdateHearingStatusWhenNotAwaitingListing() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing testHearing = Hearing.builder()
            .value(HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(testHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        HearingGetResponse hearingGetResponse = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(hearingGetResponse.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(HmcStatus.LISTED).build());
        when(hmcHearingsApiService.getHearingRequest("1")).thenReturn(hearingGetResponse);

        UpdateResult response = cancelTestHearingsService.migrate(caseDetails);

        verify(hmcHearingsApiService, never()).sendCancelHearingRequest(any(), any());
        List<Hearing> updatedHearings = (List<Hearing>) caseDetails.getData().get("hearings");
        assertThat(updatedHearings.get(0).getValue().getHearingStatus()).isEqualTo(HearingStatus.LISTED);
        assertThat(response.description()).isEqualTo(EVENT_DESCRIPTION);
        assertThat(response.summary()).isEqualTo(EVENT_SUMMARY);
    }

    @Test
    void testCancelHearingsServiceShouldUpdateHearingStatusWhenAlreadyCancelledInHmc() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing testHearing = Hearing.builder()
            .value(HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(testHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        HearingGetResponse hearingGetResponse = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(hearingGetResponse.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(HmcStatus.CANCELLED).build());
        when(hmcHearingsApiService.getHearingRequest("1")).thenReturn(hearingGetResponse);

        UpdateResult response = cancelTestHearingsService.migrate(caseDetails);

        verify(hmcHearingsApiService, never()).sendCancelHearingRequest(any(), any());
        List<Hearing> updatedHearings = (List<Hearing>) caseDetails.getData().get("hearings");
        assertThat(updatedHearings.get(0).getValue().getHearingStatus()).isEqualTo(HearingStatus.CANCELLED);
        assertThat(response.description()).isEqualTo(EVENT_DESCRIPTION);
        assertThat(response.summary()).isEqualTo(EVENT_SUMMARY);
    }

    @Test
    void testCancelHearingsServiceShouldThrowExceptionWhenHearingResponseIsNull() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing testHearing = Hearing.builder()
            .value(HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(testHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        when(hmcHearingsApiService.getHearingRequest("1")).thenReturn(null);

        RuntimeException exception = assertThrows(RuntimeException.class,
                                                  () -> cancelTestHearingsService.migrate(caseDetails));
        assertThat(exception.getMessage()).isEqualTo("No hearings were cancelled or updated for case ID 1");
        verify(hmcHearingsApiService, never()).sendCancelHearingRequest(any(), any());
    }

    @Test
    void testCancelHearingsServiceShouldThrowExceptionWhenHearingResponseRequestDetailsIsNull() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing testHearing = Hearing.builder()
            .value(HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(testHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        HearingGetResponse hearingGetResponse = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(hearingGetResponse.getRequestDetails()).thenReturn(null);
        when(hmcHearingsApiService.getHearingRequest("1")).thenReturn(hearingGetResponse);

        RuntimeException exception = assertThrows(RuntimeException.class,
                                                  () -> cancelTestHearingsService.migrate(caseDetails));
        assertThat(exception.getMessage()).isEqualTo("No hearings were cancelled or updated for case ID 1");
        verify(hmcHearingsApiService, never()).sendCancelHearingRequest(any(), any());
    }

    @Test
    void testCancelHearingsServiceShouldThrowExceptionWhenHearingsListIsNull() {
        SscsCaseData sscsCaseData = buildCaseData();
        sscsCaseData.setHearings(null);
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        RuntimeException exception = assertThrows(RuntimeException.class,
                                                  () -> cancelTestHearingsService.migrate(caseDetails));
        assertThat(exception.getMessage()).isEqualTo("No hearings found for case ID 1");
    }

    @Test
    void testCancelHearingsServiceShouldThrowExceptionWhenHearingsListIsEmpty() {
        SscsCaseData sscsCaseData = buildCaseData();
        sscsCaseData.setHearings(Collections.emptyList());
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        RuntimeException exception = assertThrows(RuntimeException.class,
                                                  () -> cancelTestHearingsService.migrate(caseDetails));
        assertThat(exception.getMessage()).isEqualTo("No hearings found for case ID 1");
    }

    @Test
    void testCancelHearingsServiceShouldSkipNonTestHearingsAndThrowExceptionIfNoTestHearingsUpdated() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing validHearing = Hearing.builder()
            .value(HearingDetails.builder()
                .hearingId("1")
                .hearingDate("2026-05-01")
                .time("10:00:00")
                .hearingStatus(HearingStatus.LISTED)
                .build())
            .build();
        sscsCaseData.setHearings(List.of(validHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        RuntimeException exception = assertThrows(RuntimeException.class,
                                                  () -> cancelTestHearingsService.migrate(caseDetails));
        assertThat(exception.getMessage()).isEqualTo("No hearings were cancelled or updated for case ID 1");
        verify(hmcHearingsApiService, never()).getHearingRequest(any());
        verify(hmcHearingsApiService, never()).sendCancelHearingRequest(any(), any());
    }

    @ParameterizedTest
    @MethodSource("nonTestHearingsProvider")
    void testCancelHearingsServiceShouldSkipPartiallyPopulatedHearingsAndThrowException(HearingDetails hearingDetails) {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing hearing = Hearing.builder().value(hearingDetails).build();
        sscsCaseData.setHearings(List.of(hearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        RuntimeException exception = assertThrows(RuntimeException.class,
                                                  () -> cancelTestHearingsService.migrate(caseDetails));
        assertThat(exception.getMessage()).isEqualTo("No hearings were cancelled or updated for case ID 1");
        verify(hmcHearingsApiService, never()).getHearingRequest(any());
        verify(hmcHearingsApiService, never()).sendCancelHearingRequest(any(), any());
    }

    private static Stream<HearingDetails> nonTestHearingsProvider() {
        return Stream.of(
            HearingDetails.builder().hearingId("1").hearingDate("2026-05-01").time(null).hearingStatus(null).build(),
            HearingDetails.builder().hearingId("1").hearingDate(null).time("10:00:00").hearingStatus(null).build(),
            HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(HearingStatus.LISTED).build()
        );
    }

    @Test
    void testCancelHearingsServiceShouldSkipHearingWithNullValueOrNullHearingId() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing nullValueHearing = Hearing.builder().value(null).build();
        Hearing nullIdHearing = Hearing.builder().value(HearingDetails.builder().hearingId(null).build()).build();
        sscsCaseData.setHearings(List.of(nullValueHearing, nullIdHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        RuntimeException exception = assertThrows(RuntimeException.class,
                                                  () -> cancelTestHearingsService.migrate(caseDetails));
        assertThat(exception.getMessage()).isEqualTo("No hearings were cancelled or updated for case ID 1");
        verify(hmcHearingsApiService, never()).getHearingRequest(any());
    }

    @Test
    void testCancelHearingsServiceShouldHandleMultipleHearingsOnlyUpdatingTestHearings() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing validHearing = Hearing.builder()
            .value(HearingDetails.builder()
                .hearingId("10")
                .hearingDate("2026-05-01")
                .time("10:00:00")
                .hearingStatus(HearingStatus.LISTED)
                .build())
            .build();
        Hearing testHearing = Hearing.builder()
            .value(HearingDetails.builder().hearingId("20").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(validHearing, testHearing));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        HearingGetResponse hearingGetResponse = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(hearingGetResponse.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(HmcStatus.AWAITING_LISTING).build());
        when(hmcHearingsApiService.getHearingRequest("20")).thenReturn(hearingGetResponse);
        when(hmcHearingsApiService.sendCancelHearingRequest(any(), eq("20")))
            .thenReturn(HearingsUpdateResponse.builder().build());

        UpdateResult response = cancelTestHearingsService.migrate(caseDetails);

        verify(hmcHearingsApiService, never()).getHearingRequest("10");
        verify(hmcHearingsApiService, times(1)).sendCancelHearingRequest(any(), eq("20"));
        List<Hearing> updatedHearings = (List<Hearing>) caseDetails.getData().get("hearings");
        assertThat(updatedHearings.get(0).getValue().getHearingStatus()).isEqualTo(HearingStatus.LISTED);
        assertThat(updatedHearings.get(1).getValue().getHearingStatus()).isEqualTo(HearingStatus.CANCELLED);
        assertThat(response.description()).isEqualTo(EVENT_DESCRIPTION);
        assertThat(response.summary()).isEqualTo(EVENT_SUMMARY);
    }

    @Test
    void testCancelHearingsServiceShouldHandleMultipleTestHearingsBothRequiringCancellation() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing testHearing1 = Hearing.builder()
            .value(HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        Hearing testHearing2 = Hearing.builder()
            .value(HearingDetails.builder().hearingId("2").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(testHearing1, testHearing2));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        HearingGetResponse response1 = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(response1.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(HmcStatus.AWAITING_LISTING).build());
        when(hmcHearingsApiService.getHearingRequest("1")).thenReturn(response1);

        HearingGetResponse response2 = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(response2.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(HmcStatus.UPDATE_REQUESTED).build());
        when(hmcHearingsApiService.getHearingRequest("2")).thenReturn(response2);

        when(hmcHearingsApiService.sendCancelHearingRequest(any(), any()))
            .thenReturn(HearingsUpdateResponse.builder().build());

        UpdateResult response = cancelTestHearingsService.migrate(caseDetails);

        verify(hmcHearingsApiService, times(1)).sendCancelHearingRequest(any(), eq("1"));
        verify(hmcHearingsApiService, times(1)).sendCancelHearingRequest(any(), eq("2"));

        List<Hearing> updatedHearings = (List<Hearing>) caseDetails.getData().get("hearings");
        assertThat(updatedHearings.get(0).getValue().getHearingStatus()).isEqualTo(HearingStatus.CANCELLED);
        assertThat(updatedHearings.get(1).getValue().getHearingStatus()).isEqualTo(HearingStatus.CANCELLED);
        assertThat(response.description()).isEqualTo(EVENT_DESCRIPTION);
        assertThat(response.summary()).isEqualTo(EVENT_SUMMARY);
    }

    @Test
    void testCancelHearingsServiceShouldHandleMultipleTestHearingsWithMixedStatuses() {
        SscsCaseData sscsCaseData = buildCaseData();
        Hearing testHearing1 = Hearing.builder()
            .value(HearingDetails.builder().hearingId("1").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        Hearing testHearing2 = Hearing.builder()
            .value(HearingDetails.builder().hearingId("2").hearingDate(null).time(null).hearingStatus(null).build())
            .build();
        sscsCaseData.setHearings(List.of(testHearing1, testHearing2));
        CaseDetails caseDetails = CaseDetails.builder().id(1L).data(buildCaseDataMap(sscsCaseData)).build();

        HearingGetResponse response1 = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(response1.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(HmcStatus.AWAITING_LISTING).build());
        when(hmcHearingsApiService.getHearingRequest("1")).thenReturn(response1);

        HearingGetResponse response2 = org.mockito.Mockito.mock(HearingGetResponse.class);
        when(response2.getRequestDetails())
            .thenReturn(RequestDetails.builder().status(HmcStatus.LISTED).build());
        when(hmcHearingsApiService.getHearingRequest("2")).thenReturn(response2);

        when(hmcHearingsApiService.sendCancelHearingRequest(any(), eq("1")))
            .thenReturn(HearingsUpdateResponse.builder().build());

        UpdateResult response = cancelTestHearingsService.migrate(caseDetails);

        verify(hmcHearingsApiService, times(1)).sendCancelHearingRequest(any(), eq("1"));
        verify(hmcHearingsApiService, never()).sendCancelHearingRequest(any(), eq("2"));

        List<Hearing> updatedHearings = (List<Hearing>) caseDetails.getData().get("hearings");
        assertThat(updatedHearings.get(0).getValue().getHearingStatus()).isEqualTo(HearingStatus.CANCELLED);
        assertThat(updatedHearings.get(1).getValue().getHearingStatus()).isEqualTo(HearingStatus.LISTED);
        assertThat(response.description()).isEqualTo(EVENT_DESCRIPTION);
        assertThat(response.summary()).isEqualTo(EVENT_SUMMARY);
    }

    @Test
    void shouldReturnEventDescription() {
        assertThat(cancelTestHearingsService.getEventDescription()).isEqualTo(EVENT_DESCRIPTION);
    }

    @Test
    void shouldReturnEventSummary() {
        assertThat(cancelTestHearingsService.getEventSummary()).isEqualTo(EVENT_SUMMARY);
    }

    @Test
    void shouldReturnEventId() {
        assertThat(cancelTestHearingsService.getEventId()).isEqualTo(EVENT_ID);
    }
}
