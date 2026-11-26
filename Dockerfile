# --- 1. ÉPÍTÉSI FÁZIS (Build stage) ---
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /app

# Másoljuk át a Maven wrapper fájlokat és a pom.xml-t a függőségek letöltéséhez
COPY .mvn/ .mvn
COPY mvnw pom.xml ./

# FONTOS: Biztosítjuk, hogy az mvnw futtatható legyen
RUN chmod +x mvnw

# Futtassuk le a függőségek letöltését
RUN ./mvnw dependency:go-offline

# Másoljuk át a teljes forráskódot
COPY src ./src

# Lefordítjuk az alkalmazást tesztek kihagyásával
RUN ./mvnw clean package -DskipTests


# --- 2. FUTTATÁSI FÁZIS (Run stage) ---
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

# Szükséges csomagok és a Chromium PPA hozzáadása a hagyományos .deb csomagokhoz
RUN apt-get update && apt-get install -y \
    software-properties-common \
    gnupg2 \
    && add-apt-repository -y ppa:xtradeb/apps \
    && apt-get update && apt-get install -y \
    chromium \
    chromium-driver \
    && rm -rf /var/lib/apt/lists/*

# Átmásoljuk az előző fázisban lefordított jar fájlt a target mappából
COPY --from=build /app/target/*.jar app.jar

# A PORT környezeti változó (Cloud Run automatikusan beállítja)
ENV PORT=8080
EXPOSE 8080

# Az alkalmazás indítása
ENTRYPOINT ["java", "-jar", "app.jar"]