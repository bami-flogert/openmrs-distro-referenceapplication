package nl.avans.openmrs.appointmentevent;

import org.openmrs.event.Event;
import org.openmrs.module.BaseModuleActivator;
import org.openmrs.module.DaemonToken;
import org.openmrs.module.DaemonTokenAware;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import nl.avans.openmrs.appointmentevent.event.AppointmentEventListener;

/**
 * Wires the module into OpenMRS:
 * <ul>
 *     <li>receives a {@link DaemonToken} so background work can run in an authenticated context;</li>
 *     <li>subscribes an {@link AppointmentEventListener} to appointment events on module start;</li>
 *     <li>unsubscribes it again on module stop.</li>
 * </ul>
 * The events themselves are fired by {@code AppointmentEventAdvice}, which is registered against
 * the Bahmni {@code AppointmentsService} through the {@code <advice>} element in config.xml.
 */
public class AppointmentEventActivator extends BaseModuleActivator implements DaemonTokenAware {

    private static final Logger log = LoggerFactory.getLogger(AppointmentEventActivator.class);

    private static volatile DaemonToken daemonToken;

    private AppointmentEventListener listener;

    @Override
    public void started() {
        this.listener = new AppointmentEventListener(daemonToken);
        Event.subscribe(AppointmentEventConstants.TOPIC, listener);
        log.info("Appointment Event module started; subscribed to topic {}", AppointmentEventConstants.TOPIC);
    }

    @Override
    public void stopped() {
        if (listener != null) {
            Event.unsubscribe(AppointmentEventConstants.TOPIC, listener);
            listener = null;
        }
        log.info("Appointment Event module stopped");
    }

    @Override
    public void setDaemonToken(DaemonToken token) {
        daemonToken = token;
    }

    public static DaemonToken getDaemonToken() {
        return daemonToken;
    }
}
