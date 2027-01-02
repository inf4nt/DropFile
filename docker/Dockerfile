FROM maven:3.9.13-amazoncorretto-25-alpine AS build

ARG WORKDIR_NAME=/build

WORKDIR $WORKDIR_NAME

COPY /dropfile-common/pom.xml dropfile-common/pom.xml
RUN mvn clean verify --fail-never -f dropfile-common
COPY /dropfile-common/src dropfile-common/src
RUN mvn install -Dmaven.test.skip=true -f dropfile-common

COPY /dropfile-store/pom.xml dropfile-store/pom.xml
RUN mvn clean verify --fail-never -f dropfile-store
COPY /dropfile-store/src dropfile-store/src
RUN mvn install -Dmaven.test.skip=true -f dropfile-store

COPY /dropfile-client/pom.xml dropfile-client/pom.xml
RUN mvn clean verify --fail-never -f dropfile-client
COPY /dropfile-client/src dropfile-client/src
RUN mvn install -Dmaven.test.skip=true -f dropfile-client

COPY /dropfile-daemon/pom.xml dropfile-daemon/pom.xml
RUN mvn clean verify --fail-never -f dropfile-daemon
COPY /dropfile-daemon/src dropfile-daemon/src
RUN mvn package -Dmaven.test.skip=true -f dropfile-daemon

COPY /dropfile-cli/pom.xml dropfile-cli/pom.xml
RUN mvn clean verify --fail-never -f dropfile-cli
COPY /dropfile-cli/src dropfile-cli/src
RUN mvn package -Dmaven.test.skip=true -f dropfile-cli

COPY /dropfile-tui/pom.xml dropfile-tui/pom.xml
RUN mvn clean verify --fail-never -f dropfile-tui
COPY /dropfile-tui/src dropfile-tui/src
RUN mvn package -Dmaven.test.skip=true -f dropfile-tui

FROM bellsoft/liberica-openjre-alpine:25

ARG WORKDIR_NAME=/app
WORKDIR $WORKDIR_NAME

COPY --from=build /build/dropfile-daemon/target/*.jar $WORKDIR_NAME/daemon.jar
COPY --from=build /build/dropfile-cli/target/*.jar $WORKDIR_NAME/cli.jar
COPY --from=build /build/dropfile-tui/target/*.jar $WORKDIR_NAME/tui.jar

# The daemon is the main process. The CLI and the terminal interface run through `docker exec`
# (see dropfile-cli.docker.wrapper.sh and dropfile-tui.docker.wrapper.sh).
ENTRYPOINT ["java", "-jar", "daemon.jar"]
