package nl.avans.openmrs.appointmentevent;

/**
 * Shared constants for the Appointment Event module.
 */
public final class AppointmentEventConstants {

    private AppointmentEventConstants() {
    }

    /** Global property holding the HTTP(S) endpoint of the communication module. */
    public static final String GP_WEBHOOK_URL = "appointmentevent.webhookUrl";

    /** Global property whose value is sent as the {@code X-Api-Key} header (intake auth). */
    public static final String GP_API_KEY = "appointmentevent.apiKey";

    /** JMS topic the advice publishes to and the listener subscribes on. */
    public static final String TOPIC = "nl.avans.appointmentevent.appointment";

    /** EventMessage key carrying the appointment uuid (for logging/idempotency). */
    public static final String MSG_KEY_UUID = "uuid";

    /** EventMessage key carrying the action (CREATED/UPDATED/VOIDED). */
    public static final String MSG_KEY_ACTION = "action";

    /** EventMessage key carrying the pre-built FHIR Appointment JSON payload. */
    public static final String MSG_KEY_PAYLOAD = "payload";
}
