package com.tomato.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "tomato")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Payment payment = new Payment();
    private Dispatch dispatch = new Dispatch();
    private Location location = new Location();
    private Tracking tracking = new Tracking();
    private RateLimit rateLimit = new RateLimit();
    private Ai ai = new Ai();
    private Eval eval = new Eval();

    public Jwt getJwt() { return jwt; }
    public void setJwt(Jwt jwt) { this.jwt = jwt; }
    public Payment getPayment() { return payment; }
    public void setPayment(Payment payment) { this.payment = payment; }
    public Dispatch getDispatch() { return dispatch; }
    public void setDispatch(Dispatch dispatch) { this.dispatch = dispatch; }
    public Location getLocation() { return location; }
    public void setLocation(Location location) { this.location = location; }
    public Tracking getTracking() { return tracking; }
    public void setTracking(Tracking tracking) { this.tracking = tracking; }
    public RateLimit getRateLimit() { return rateLimit; }
    public void setRateLimit(RateLimit rateLimit) { this.rateLimit = rateLimit; }
    public Ai getAi() { return ai; }
    public void setAi(Ai ai) { this.ai = ai; }
    public Eval getEval() { return eval; }
    public void setEval(Eval eval) { this.eval = eval; }

    public static class Jwt {
        private String secret;
        private long expirationSeconds = 86400;

        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
        public long getExpirationSeconds() { return expirationSeconds; }
        public void setExpirationSeconds(long expirationSeconds) { this.expirationSeconds = expirationSeconds; }
    }

    public static class Payment {
        private String webhookSecret;
        private long timestampToleranceSeconds = 300;

        public String getWebhookSecret() { return webhookSecret; }
        public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }
        public long getTimestampToleranceSeconds() { return timestampToleranceSeconds; }
        public void setTimestampToleranceSeconds(long timestampToleranceSeconds) { this.timestampToleranceSeconds = timestampToleranceSeconds; }
    }

    public static class Dispatch {
        private double initialRadiusKm = 5.0;
        private double maxRadiusKm = 20.0;
        private double radiusStepKm = 5.0;
        private int offerTtlSeconds = 30;
        private int maxRetries = 5;
        private boolean batchingEnabled = true;
        private double batchingMaxDetourKm = 2.0;
        private boolean surgeEnabled = true;
        private boolean workerEnabled = true;

        public double getInitialRadiusKm() { return initialRadiusKm; }
        public void setInitialRadiusKm(double initialRadiusKm) { this.initialRadiusKm = initialRadiusKm; }
        public double getMaxRadiusKm() { return maxRadiusKm; }
        public void setMaxRadiusKm(double maxRadiusKm) { this.maxRadiusKm = maxRadiusKm; }
        public double getRadiusStepKm() { return radiusStepKm; }
        public void setRadiusStepKm(double radiusStepKm) { this.radiusStepKm = radiusStepKm; }
        public int getOfferTtlSeconds() { return offerTtlSeconds; }
        public void setOfferTtlSeconds(int offerTtlSeconds) { this.offerTtlSeconds = offerTtlSeconds; }
        public int getMaxRetries() { return maxRetries; }
        public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }
        public boolean isBatchingEnabled() { return batchingEnabled; }
        public void setBatchingEnabled(boolean batchingEnabled) { this.batchingEnabled = batchingEnabled; }
        public double getBatchingMaxDetourKm() { return batchingMaxDetourKm; }
        public void setBatchingMaxDetourKm(double batchingMaxDetourKm) { this.batchingMaxDetourKm = batchingMaxDetourKm; }
        public boolean isSurgeEnabled() { return surgeEnabled; }
        public void setSurgeEnabled(boolean surgeEnabled) { this.surgeEnabled = surgeEnabled; }
        public boolean isWorkerEnabled() { return workerEnabled; }
        public void setWorkerEnabled(boolean workerEnabled) { this.workerEnabled = workerEnabled; }
    }

    public static class Location {
        private int offlineThresholdSeconds = 60;
        private int dbSyncIntervalSeconds = 30;

        public int getOfflineThresholdSeconds() { return offlineThresholdSeconds; }
        public void setOfflineThresholdSeconds(int offlineThresholdSeconds) { this.offlineThresholdSeconds = offlineThresholdSeconds; }
        public int getDbSyncIntervalSeconds() { return dbSyncIntervalSeconds; }
        public void setDbSyncIntervalSeconds(int dbSyncIntervalSeconds) { this.dbSyncIntervalSeconds = dbSyncIntervalSeconds; }
    }

    public static class Tracking {
        private double defaultSpeedKmh = 25.0;
        private long heartbeatIntervalMs = 15000;
        private long emitterTimeoutMs = 1800000;

        public double getDefaultSpeedKmh() { return defaultSpeedKmh; }
        public void setDefaultSpeedKmh(double defaultSpeedKmh) { this.defaultSpeedKmh = defaultSpeedKmh; }
        public long getHeartbeatIntervalMs() { return heartbeatIntervalMs; }
        public void setHeartbeatIntervalMs(long heartbeatIntervalMs) { this.heartbeatIntervalMs = heartbeatIntervalMs; }
        public long getEmitterTimeoutMs() { return emitterTimeoutMs; }
        public void setEmitterTimeoutMs(long emitterTimeoutMs) { this.emitterTimeoutMs = emitterTimeoutMs; }
    }

    public static class RateLimit {
        private boolean enabled = true;
        private int requestsPerMinute = 600;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getRequestsPerMinute() { return requestsPerMinute; }
        public void setRequestsPerMinute(int requestsPerMinute) { this.requestsPerMinute = requestsPerMinute; }
    }

    public static class Ai {
        private String baseUrl = "https://api.groq.com/openai/v1";
        private String apiKey = "";
        private String model = "openai/gpt-oss-20b";
        private int timeoutSeconds = 6;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    }

    public static class Eval {
        private boolean enabled = false;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }
}
