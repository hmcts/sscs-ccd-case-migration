package uk.gov.hmcts.reform.migration.query;

import org.springframework.stereotype.Component;

@Component
public class CancelTestHearingQuery extends ElasticSearchQuery {

    static final String SEARCH_QUERY = """
        {
          "_source": [
            "reference"
          ],
          "size":  %s,
          "query": {
            "bool": {
              "filter": [
                {
                  "exists": {
                    "field": "data.hearings.value.hearingId"
                  }
                }
              ],
              "must_not": [
                {
                  "exists": {
                    "field": "data.hearings.value.hearingDate"
                  }
                },
                {
                  "exists": {
                    "field": "data.hearings.value.time"
                  }
                },
                {
                  "exists": {
                    "field": "data.hearings.value.hearingStatus"
                  }
                }
              ]
            }
          },
          "sort": [
            {
              "reference.keyword": "asc"
            }
          ]
        """;


    @Override
    protected String getStartQuery() {
        return SEARCH_QUERY;
    }
}
