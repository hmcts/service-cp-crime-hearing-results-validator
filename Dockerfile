# See ci-build-publish.yml which sets baseImage=hmcts/apm-services:25-jre and agentDemand:ubuntu-j25
# azure pipeline replaces $BASE_IMAGE with crmdvrepo01.azurecr.io + $baseImage
# This image has the hmcts self signing certificate authority added to truststore so we dont need to worry about about the certs
# If pulling this locally we need to authenticate to acr ... az login; az acr login -n crmdvrepo01
ARG BASE_IMAGE
# Fallback pinned to digest so the tag can't be silently repointed upstream
# The default is only used for a local build; ADO substitutes the ACR base. Kept on the same
# Ubuntu release as that base (24.04) so a local image resembles the deployed one -- the
# digest this replaced was Ubuntu 26.04, which carries a pebble binary we never deploy.
FROM ${BASE_IMAGE:-eclipse-temurin:25-jre-noble@sha256:22979b66470fe2b26bfe2716793388ddcc131cc6965772f1d0383c8154138fdd}

# Apply all pending Ubuntu security updates on top of the base image, then install curl for
# debugging. Upgrading everything (rather than a hand-maintained --only-upgrade package list)
# means a newly published OS fix is picked up on the next build without editing this file --
# both for the CI/GHCR image (pinned eclipse-temurin digest) and the ADO-deployed image built
# from crmdvrepo01.azurecr.io/hmcts/apm-services:25-jre, whose patch level we cannot verify
# here. Previously listed explicitly: CVE-2026-84782 (openssl), CVE-2026-111497 (libbrotli1),
# CVE-2026-109518 (apt), CVE-2026-136270 (glibc: libc6, libc-bin, locales).
RUN apt-get update \
    && apt-get upgrade -y \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# run as non-root ... group and user "app"
RUN groupadd -r app && useradd -r -g app app
WORKDIR /app

# ---- Application files ----
COPY docker/* /app/
COPY build/libs/*.jar /app/

USER app
ENTRYPOINT ["/bin/sh","./startup.sh"]