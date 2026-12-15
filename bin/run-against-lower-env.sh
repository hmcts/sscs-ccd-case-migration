#!/usr/bin/env bash
# Run sscs-ccd-case-migration locally against AAT, Demo or a Preview PR.
#
# Usage:   bin/run-against-lower-env.sh aat|demo|pr-<number>
# Example: bin/run-against-lower-env.sh pr-1234
#
# Exports the service URLs for the environment, loads the secrets from the Key Vault (Preview uses AAT) into this
# process only, and runs ./gradlew bootRun. Requires `az login`.
set -euo pipefail
set +x

ENVIRONMENT="${1:-}"
case "${ENVIRONMENT}" in
  aat | demo)
    SERVICES_ENV="${ENVIRONMENT}"
    CCD_URL="http://ccd-data-store-api-${ENVIRONMENT}.service.core-compute-${ENVIRONMENT}.internal"
    ;;
  pr-[0-9]*)
    SERVICES_ENV="aat"
    CCD_URL="https://ccd-data-store-api-sscs-tribunals-api-${ENVIRONMENT}.preview.platform.hmcts.net"
    ;;
  *)
    echo "Usage: $0 aat|demo|pr-<number>" >&2
    exit 1
    ;;
esac

cd "$(dirname "$0")/.."
if [[ -f src/main/resources/application-local.properties ]]; then
  echo "Found src/main/resources/application-local.properties"
fi

export IDAM_CLIENT_ID=sscs
export CCD_DATA_STORE_API_BASE_URL="${CCD_URL}"
export IDAM_S2S_URL="http://rpe-service-auth-provider-${SERVICES_ENV}.service.core-compute-${SERVICES_ENV}.internal"
export IDAM_API_URL="https://idam-api.${SERVICES_ENV}.platform.hmcts.net"
export IDAM_OIDC_URL="https://idam-web-public.${SERVICES_ENV}.platform.hmcts.net"
export HMC_API_URL="http://hmc-cft-hearing-service-${SERVICES_ENV}.service.core-compute-${SERVICES_ENV}.internal"
export RD_LOCATION_REF_API_URL="http://rd-location-ref-api-${SERVICES_ENV}.service.core-compute-${SERVICES_ENV}.internal"
export JUDICIAL_REF_API_URL="http://rd-judicial-api-${SERVICES_ENV}.service.core-compute-${SERVICES_ENV}.internal"
export JAVA_OPTS=-Xmx4G

# Set environment variable from Azure secret vault
# Parameters: <FT_ENVIRONMENT variable name> <Secret Name>
load_secret () {
  export "$1"="$(az keyvault secret show --name "$2" --vault-name "sscs-${SERVICES_ENV}" --query "value" | sed -e 's/^"//' -e 's/"$//')"
}

echo "Fetching secrets..."

load_secret "IDAM_OAUTH2_DATA_STORE_CLIENT_SECRET" "idam-sscs-oauth2-client-secret"
load_secret "IDAM_USER" "idam-sscs-systemupdate-user"
load_secret "IDAM_PASS" "idam-sscs-systemupdate-password"
load_secret "DATA_STORE_IDAM_KEY" "sscs-s2s-secret"
load_secret "IDAM_SSCS_SYSTEMUPDATE_USER" "idam-sscs-systemupdate-user"
load_secret "IDAM_SSCS_SYSTEMUPDATE_PASSWORD" "idam-sscs-systemupdate-password"

echo "Start app..."

exec ./gradlew bootRun
