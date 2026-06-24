package nl.avans.openmrs.appointmentevent.event;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import javax.jms.MapMessage;
import javax.jms.Message;

import org.openmrs.api.context.Context;
import org.openmrs.api.context.Daemon;
import org.openmrs.event.EventListener;
import org.openmrs.module.DaemonToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import nl.avans.openmrs.appointmentevent.AppointmentEventConstants;

/**
 * Delivers appointment events to the external communication module's FHIR intake endpoint.
 *
 * <p>The FHIR payload is built by the advice (on the request thread, within the transaction) and
 * carried in the event, so this listener is a pure relay: it reads the payload and POSTs it. That
 * avoids re-fetching the appointment, which previously raced with the not-yet-committed
 * transaction. Delivery runs on a daemon thread, which provides an authenticated OpenMRS context
 * for reading the configuration global properties and keeps the HTTP call off the JMS thread
 * (temporal decoupling).</p>
 */
public class AppointmentEventListener implements EventListener {

    private static final Logger log = LoggerFactory.getLogger(AppointmentEventListener.class);

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 10000;

    private final DaemonToken daemonToken;

    public AppointmentEventListener(DaemonToken daemonToken) {
        this.daemonToken = daemonToken;
    }

    @Override
    public void onMessage(final Message message) {
        try {
            if (!(message instanceof MapMessage)) {
                return;
            }
            final MapMessage map = (MapMessage) message;
            final String payload = safeGet(map, AppointmentEventConstants.MSG_KEY_PAYLOAD);
            if (isBlank(payload)) {
                return;
            }
            final String uuid = safeGet(map, AppointmentEventConstants.MSG_KEY_UUID);
            String action = safeGet(map, AppointmentEventConstants.MSG_KEY_ACTION);
            final String resolvedAction = isBlank(action) ? "UPDATED" : action;

            if (daemonToken == null) {
                log.warn("No daemon token available; cannot deliver appointment event {}", uuid);
                return;
            }

            Daemon.runInDaemonThread(new Runnable() {
                @Override
                public void run() {
                    deliver(payload, resolvedAction, uuid);
                }
            }, daemonToken);
        } catch (Exception e) {
            log.error("Failed to handle appointment event message", e);
        }
    }

    private void deliver(String payload, String action, String uuid) {
        try {
            String url = Context.getAdministrationService()
                    .getGlobalProperty(AppointmentEventConstants.GP_WEBHOOK_URL);
            if (isBlank(url)) {
                log.debug("No webhook URL configured ({}); skipping", AppointmentEventConstants.GP_WEBHOOK_URL);
                return;
            }
            String apiKey = Context.getAdministrationService()
                    .getGlobalProperty(AppointmentEventConstants.GP_API_KEY);

            post(url, apiKey, action, uuid, payload);
        } catch (Exception e) {
            log.error("Failed to deliver appointment event for {}", uuid, e);
        }
    }

    private void post(String url, String apiKey, String action, String uuid, String payload) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Content-Type", "application/fhir+json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/fhir+json");
            if (!isBlank(action)) {
                conn.setRequestProperty("X-Event-Action", action);
            }
            if (!isBlank(apiKey)) {
                conn.setRequestProperty("X-Api-Key", apiKey);
            }

            byte[] body = payload.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
            }

            int code = conn.getResponseCode();
            String response = readBody(code < 400 ? conn.getInputStream() : conn.getErrorStream());
            if (code >= 200 && code < 300) {
                log.info("Delivered {} event for appointment {} to {} (HTTP {})", action, uuid, url, code);
                // Lightweight FHIR OperationOutcome awareness without a JSON/FHIR parser.
                if (response != null && response.contains("\"resourceType\":\"OperationOutcome\"")
                        && response.contains("\"severity\":\"error\"")) {
                    log.warn("Consumer acknowledged with an OperationOutcome error: {}", response);
                }
            } else {
                log.warn("Webhook {} returned HTTP {} for appointment {}: {}", url, code, uuid, response);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String readBody(InputStream in) {
        if (in == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        } catch (Exception e) {
            return null;
        }
        return sb.toString();
    }

    private static String safeGet(MapMessage map, String key) {
        try {
            return map.getString(key);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
