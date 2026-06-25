package nl.avans.openmrs.appointmentevent.advice;

import java.lang.reflect.Method;
import java.util.List;

import org.openmrs.event.Event;
import org.openmrs.event.EventMessage;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.AfterReturningAdvice;

import nl.avans.openmrs.appointmentevent.AppointmentEventConstants;
import nl.avans.openmrs.appointmentevent.fhir.FhirAppointmentMapper;

/**
 * AOP advice registered against {@code AppointmentsService} via the {@code <advice>} element in
 * config.xml. After a mutating service call returns successfully, it publishes a corresponding
 * event onto the OpenMRS Event module (ActiveMQ).
 *
 * <p>The Bahmni appointments module has no hard delete: cancelling an appointment is a status
 * change to {@code Cancelled}. That case is mapped to {@link Event.Action#VOIDED} so downstream
 * consumers can treat it as a delete; all other status changes map to {@link Event.Action#UPDATED}.</p>
 *
 * <p>Event publishing must never break the appointment transaction, so all failures are caught
 * and logged. The advice runs after the service method returns (after-returning), so an event is
 * only fired when the save/update actually succeeded.</p>
 */
public class AppointmentEventAdvice implements AfterReturningAdvice {

    private static final Logger log = LoggerFactory.getLogger(AppointmentEventAdvice.class);

    private static final String CANCELLED = "Cancelled";

    @Override
    public void afterReturning(Object returnValue, Method method, Object[] args, Object target) {
        try {
            switch (method.getName()) {
                case "validateAndSave":
                    if (returnValue instanceof Appointment) {
                        Appointment saved = (Appointment) returnValue;
                        fire(wasNew(args, saved) ? Event.Action.CREATED : Event.Action.UPDATED, saved);
                    }
                    break;

                case "reschedule":
                    if (returnValue instanceof Appointment) {
                        fire(Event.Action.UPDATED, (Appointment) returnValue);
                    }
                    break;

                case "changeStatus":
                    if (args != null && args.length >= 2 && args[0] instanceof Appointment) {
                        boolean cancelled = args[1] != null && CANCELLED.equalsIgnoreCase(args[1].toString());
                        fire(cancelled ? Event.Action.VOIDED : Event.Action.UPDATED, (Appointment) args[0]);
                    }
                    break;

                case "changeStatusForAppointments":
                    if (returnValue instanceof List) {
                        boolean cancelled = args != null && args.length >= 2
                                && args[1] == AppointmentStatus.Cancelled;
                        for (Object o : (List<?>) returnValue) {
                            if (o instanceof Appointment) {
                                fire(cancelled ? Event.Action.VOIDED : Event.Action.UPDATED, (Appointment) o);
                            }
                        }
                    }
                    break;

                case "undoStatusChange":
                    if (args != null && args.length >= 1 && args[0] instanceof Appointment) {
                        fire(Event.Action.UPDATED, (Appointment) args[0]);
                    }
                    break;

                default:
                    // Not an event-producing method; ignore.
                    break;
            }
        } catch (Exception e) {
            log.error("Failed to publish appointment event for {}", method.getName(), e);
        }
    }

    private void fire(Event.Action action, Appointment appointment) {
        if (appointment == null || appointment.getUuid() == null) {
            return;
        }
        // Build the FHIR payload here, on the request thread, while the entity (and its lazy
        // associations) are still attached to the open Hibernate session. The payload is carried
        // in the event so the listener never has to re-fetch the appointment — which previously
        // raced with the not-yet-committed transaction.
        EventMessage message = new EventMessage();
        message.put(AppointmentEventConstants.MSG_KEY_ACTION, action.name());
        message.put(AppointmentEventConstants.MSG_KEY_UUID, appointment.getUuid());
        message.put(AppointmentEventConstants.MSG_KEY_PAYLOAD,
                FhirAppointmentMapper.toFhirAppointment(appointment));
        Event.fireEvent(AppointmentEventConstants.TOPIC, message);
        if (log.isDebugEnabled()) {
            log.debug("Fired {} event for appointment {}", action, appointment.getUuid());
        }
    }

    /**
     * Determines whether a {@code validateAndSave} call created a new appointment.
     * For the {@code validateAndSave(Appointment)} overload the incoming argument still has a
     * {@code null} id when it is new. For the {@code validateAndSave(Supplier)} overload no
     * pre-state is available, so we fall back to the absence of a {@code dateChanged} timestamp.
     */
    private boolean wasNew(Object[] args, Appointment saved) {
        if (args != null && args.length > 0 && args[0] instanceof Appointment) {
            return ((Appointment) args[0]).getAppointmentId() == null;
        }
        return saved.getDateChanged() == null;
    }
}
