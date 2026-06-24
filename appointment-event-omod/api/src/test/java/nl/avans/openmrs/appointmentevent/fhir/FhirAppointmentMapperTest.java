package nl.avans.openmrs.appointmentevent.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Date;

import org.junit.Test;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.PersonName;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentStatus;

/**
 * Unit tests for the FHIR R4 Appointment serialisation and status mapping.
 * Pure logic, no running OpenMRS required.
 */
public class FhirAppointmentMapperTest {

    @Test
    public void fhirStatus_mapsKnownStatuses() {
        assertEquals("pending", FhirAppointmentMapper.fhirStatus(AppointmentStatus.Requested));
        assertEquals("booked", FhirAppointmentMapper.fhirStatus(AppointmentStatus.Scheduled));
        assertEquals("fulfilled", FhirAppointmentMapper.fhirStatus(AppointmentStatus.Completed));
        assertEquals("cancelled", FhirAppointmentMapper.fhirStatus(AppointmentStatus.Cancelled));
        assertEquals("noshow", FhirAppointmentMapper.fhirStatus(AppointmentStatus.Missed));
    }

    @Test
    public void fhirStatus_defaultsToBookedForNull() {
        assertEquals("booked", FhirAppointmentMapper.fhirStatus(null));
    }

    @Test
    public void toFhirAppointment_buildsValidResourceShell() {
        Appointment a = new Appointment();
        a.setUuid("appt-123");
        a.setStatus(AppointmentStatus.Scheduled);
        a.setStartDateTime(new Date(0L)); // 1970-01-01T00:00:00Z

        String json = FhirAppointmentMapper.toFhirAppointment(a);

        assertTrue(json, json.contains("\"resourceType\":\"Appointment\""));
        assertTrue(json, json.contains("\"id\":\"appt-123\""));
        assertTrue(json, json.contains("\"status\":\"booked\""));
        assertTrue(json, json.contains("\"start\":\"1970-01-01T00:00:00Z\""));
        // Intake service requires an identifier carrying the OpenMRS appointment UUID.
        assertTrue(json, json.contains("\"system\":\"http://openmrs.org/appointment\""));
        assertTrue(json, json.contains("\"value\":\"appt-123\""));
        // FHIR requires at least one participant even when none is set.
        assertTrue(json, json.contains("\"participant\":["));
    }

    @Test
    public void toFhirAppointment_includesPatientAndLocationParticipants() {
        Patient patient = new Patient();
        patient.setUuid("pat-9");
        patient.addName(new PersonName("John", null, "Doe"));

        Location location = new Location();
        location.setUuid("loc-5");
        location.setName("Outpatient");

        Appointment a = new Appointment();
        a.setUuid("appt-456");
        a.setStatus(AppointmentStatus.Cancelled);
        a.setPatient(patient);
        a.setLocation(location);

        String json = FhirAppointmentMapper.toFhirAppointment(a);

        assertTrue(json, json.contains("\"status\":\"cancelled\""));
        assertTrue(json, json.contains("\"reference\":\"Patient/pat-9\""));
        assertTrue(json, json.contains("\"display\":\"John Doe\""));
        assertTrue(json, json.contains("\"reference\":\"Location/loc-5\""));
        assertTrue(json, json.contains("\"display\":\"Outpatient\""));
    }

    @Test
    public void toFhirAppointment_escapesSpecialCharacters() {
        Appointment a = new Appointment();
        a.setUuid("appt-7");
        a.setStatus(AppointmentStatus.Scheduled);
        a.setComments("line1\nwith \"quotes\"");

        String json = FhirAppointmentMapper.toFhirAppointment(a);

        assertTrue(json, json.contains("\\n"));
        assertTrue(json, json.contains("\\\"quotes\\\""));
    }
}
