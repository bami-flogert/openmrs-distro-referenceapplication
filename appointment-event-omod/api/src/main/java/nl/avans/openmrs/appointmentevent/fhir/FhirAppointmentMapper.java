package nl.avans.openmrs.appointmentevent.fhir;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import org.openmrs.Patient;
import org.openmrs.PersonAttribute;
import org.openmrs.PersonName;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentStatus;

/**
 * Builds a FHIR R4 {@code Appointment} resource from a Bahmni {@link Appointment}, shaped for the
 * notification module's intake endpoint ({@code POST /fhir/Appointment/{organizationKey}}).
 *
 * <p>The intake service requires an {@code identifier} carrying the OpenMRS appointment UUID and a
 * Patient participant, and reads SMS/email/location from custom extensions. The FHIR2 module does
 * not translate the Bahmni appointment model, so the resource is built explicitly here. The class
 * is dependency-free and side-effect-free, which keeps it unit-testable.</p>
 */
public final class FhirAppointmentMapper {

    /** Identifier system the intake service matches on (OpenMRS appointment UUID). */
    private static final String APPOINTMENT_SYSTEM = "http://openmrs.org/appointment";

    /** Base URL for the notification module's custom extensions. */
    private static final String EXT_BASE = "http://notification-module.local/StructureDefinition/";

    // Candidate OpenMRS person attribute type names; first non-blank match wins.
    private static final String[] PHONE_ATTRS = {"Telephone Number", "phoneNumber", "Phone"};
    private static final String[] EMAIL_ATTRS = {"Email address", "Email", "emailAddress"};

    private FhirAppointmentMapper() {
    }

    public static String toFhirAppointment(Appointment a) {
        StringBuilder sb = new StringBuilder(512);
        sb.append('{');
        sb.append("\"resourceType\":\"Appointment\"");
        kv(sb, "id", a.getUuid());

        // identifier (required by the intake service)
        if (a.getUuid() != null) {
            sb.append(",\"identifier\":[{\"system\":\"").append(APPOINTMENT_SYSTEM)
              .append("\",\"value\":\"").append(escape(a.getUuid())).append("\"}]");
        }

        sb.append(",\"status\":\"").append(fhirStatus(a.getStatus())).append('"');
        kv(sb, "start", iso(a.getStartDateTime()));
        kv(sb, "end", iso(a.getEndDateTime()));
        kv(sb, "patientInstruction", a.getComments());

        if (a.getService() != null && a.getService().getName() != null) {
            sb.append(",\"serviceType\":[{\"text\":\"")
              .append(escape(a.getService().getName())).append("\"}]");
        }

        // participant (required: at least one Patient)
        sb.append(",\"participant\":[");
        boolean wrote = false;
        Patient patient = a.getPatient();
        if (patient != null) {
            sb.append(participant("Patient/" + nz(patient.getUuid()), fullName(patient)));
            wrote = true;
        }
        if (a.getLocation() != null) {
            if (wrote) {
                sb.append(',');
            }
            sb.append(participant("Location/" + nz(a.getLocation().getUuid()), a.getLocation().getName()));
            wrote = true;
        }
        if (!wrote) {
            // A FHIR Appointment requires at least one participant.
            sb.append("{\"actor\":{\"display\":\"unknown\"},\"status\":\"needs-action\"}");
        }
        sb.append(']');

        // extensions read by the notification module (phone/email/location)
        List<String> extensions = new ArrayList<>();
        String phone = personAttr(patient, PHONE_ATTRS);
        if (phone != null) {
            extensions.add(stringExtension("patient-phone", phone));
        }
        String email = personAttr(patient, EMAIL_ATTRS);
        if (email != null) {
            extensions.add(stringExtension("patient-email", email));
        }
        if (a.getLocation() != null && a.getLocation().getName() != null) {
            extensions.add(stringExtension("location-text", a.getLocation().getName()));
        }
        if (!extensions.isEmpty()) {
            sb.append(",\"extension\":[").append(String.join(",", extensions)).append(']');
        }

        sb.append('}');
        return sb.toString();
    }

    /** Maps the OpenMRS/Bahmni appointment status to a FHIR R4 Appointment.status code. */
    public static String fhirStatus(AppointmentStatus status) {
        if (status == null) {
            return "booked";
        }
        switch (status.name()) {
            case "Requested":
                return "pending";
            case "Scheduled":
                return "booked";
            case "CheckedIn":
                return "arrived";
            case "Completed":
                return "fulfilled";
            case "Cancelled":
                return "cancelled";
            case "Missed":
                return "noshow";
            case "WaitList":
                return "waitlist";
            default:
                return "booked";
        }
    }

    private static String stringExtension(String name, String value) {
        return "{\"url\":\"" + EXT_BASE + name + "\",\"valueString\":\"" + escape(value) + "\"}";
    }

    private static String participant(String reference, String display) {
        StringBuilder p = new StringBuilder(96);
        p.append("{\"actor\":{\"reference\":\"").append(escape(reference)).append('"');
        if (display != null) {
            p.append(",\"display\":\"").append(escape(display)).append('"');
        }
        p.append("},\"status\":\"accepted\"}");
        return p.toString();
    }

    /** Returns the first non-blank value among the given person attribute type names. */
    private static String personAttr(Patient patient, String... attributeNames) {
        if (patient == null) {
            return null;
        }
        for (String name : attributeNames) {
            PersonAttribute attr = patient.getAttribute(name);
            if (attr != null && attr.getValue() != null && !attr.getValue().trim().isEmpty()) {
                return attr.getValue();
            }
        }
        return null;
    }

    /** Appends {@code ,"key":"value"} only when value is non-null. */
    private static void kv(StringBuilder sb, String key, String value) {
        if (value != null) {
            sb.append(',').append('"').append(escape(key)).append("\":\"")
              .append(escape(value)).append('"');
        }
    }

    private static String fullName(Patient patient) {
        if (patient == null) {
            return null;
        }
        PersonName name = patient.getPersonName();
        return name == null ? null : name.getFullName();
    }

    private static String iso(Date date) {
        if (date == null) {
            return null;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(date);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String escape(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.toString();
    }
}
