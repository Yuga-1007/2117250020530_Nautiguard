# NAUTIGUARD Java backend (ServerMain) - HTTP 5050, UDP discovery 5051, RMI 1099/1100
# The Swing dashboard is a desktop GUI and is NOT containerised: run it on the host (run-dashboard.bat).

# ---------- build stage: compile the sources (replaces the Eclipse build) ----------
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY java/NautiGuard/lib/ lib/
COPY java/NautiGuard/src/ src/
RUN find src -name "*.java" > sources.txt \
 && javac --release 17 -encoding UTF-8 -cp lib/mysql-connector-j-8.4.0.jar -d out @sources.txt \
 # schema.sql is loaded from the classpath at startup
 && cp src/com/nautiguard/database/schema.sql out/com/nautiguard/database/

# ---------- runtime stage ----------
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/out/ classes/
COPY --from=build /src/lib/ lib/

ENV DB_HOST=mysql \
    DB_PORT=3306 \
    DB_NAME=nautiguard \
    DB_USER=nautiguard \
    DB_PASSWORD= \
    RMI_HOST=127.0.0.1

EXPOSE 5050/tcp 5051/udp 1099/tcp 1100/tcp

# Write db.properties from environment variables (no password baked into the image), then start the server.
ENTRYPOINT ["sh", "-c", "printf 'db.host=%s\\ndb.port=%s\\ndb.name=%s\\ndb.user=%s\\ndb.password=%s\\n' \"$DB_HOST\" \"$DB_PORT\" \"$DB_NAME\" \"$DB_USER\" \"$DB_PASSWORD\" > /app/db.properties && exec java -Dnautiguard.rmi.host=\"$RMI_HOST\" -Dnautiguard.db.config=/app/db.properties -cp 'classes:lib/*' com.nautiguard.app.ServerMain"]
