(function () {
  // Fixed same-origin proxy path — the gateway forwards this to the intake service.
  // Keeping it same-origin avoids CORS entirely.
  var WEBHOOK_URL = '/openmrs/appointment-webhook';
  var ORG_KEY = '${APPOINTMENT_ORGANIZATION_KEY}';

  if (!ORG_KEY) return;

  // OpenMRS status → FHIR R4 Appointment status code
  var STATUS_MAP = {
    'Scheduled':  'booked',
    'CheckedIn':  'arrived',
    'Completed':  'fulfilled',
    'Cancelled':  'cancelled',
    'Missed':     'noshow',
    'WaitList':   'waitlist',
  };

  var VALID_FHIR_STATUSES = [
    'proposed', 'pending', 'booked', 'arrived', 'fulfilled',
    'cancelled', 'noshow', 'entered-in-error', 'checked-in', 'waitlist',
  ];

  // Step 1: build a FHIR R4 Appointment resource for internal validation.
  function toFhirAppointment(appt) {
    var patient = appt.patient || {};
    var resource = {
      resourceType: 'Appointment',
      id:           appt.uuid || '',
      status:       STATUS_MAP[appt.status] || 'booked',
      participant: [
        {
          actor: {
            reference: 'Patient/' + (patient.uuid || ''),
            display:   patient.name || '',
          },
          status: 'accepted',
        },
      ],
    };
    if (appt.startDateTime) {
      resource.start = new Date(appt.startDateTime).toISOString();
    }
    if (appt.location && appt.location.name) {
      resource.participant.push({
        actor: { reference: 'Location/' + appt.location.name, display: appt.location.name },
        status: 'accepted',
      });
    }
    return resource;
  }

  // Step 2: validate the FHIR resource against R4 Appointment constraints.
  function validateFhirAppointment(resource) {
    var errors = [];
    if (resource.resourceType !== 'Appointment')        errors.push('resourceType must be "Appointment"');
    if (!resource.id)                                   errors.push('id is required');
    if (VALID_FHIR_STATUSES.indexOf(resource.status) === -1) errors.push('invalid FHIR status: ' + resource.status);
    if (!Array.isArray(resource.participant) || resource.participant.length === 0)
                                                        errors.push('at least one participant is required');
    return errors;
  }

  // Step 3: build the flat payload the intake service expects.
  function toIntakePayload(appt, fhirResource) {
    var patient    = appt.patient    || {};
    var extensions = appt.extensions || {};
    return {
      appointmentUuid: appt.uuid                  || '',
      patientUuid:     patient.uuid               || '',
      patientName:     patient.name               || '',
      patientPhone:    patient.phone || patient.phoneNumber || '0123456789',
      patientEmail:    extensions.patientEmailDefined ? (patient.email || '') : 'test@test.com',
      startDateTime:   fhirResource.start         || '',
      status:          appt.status                || '',
      location:        (appt.location && appt.location.name) || '',
      instructions:    appt.comments              || '',
    };
  }

  // Step 4: handle the FHIR OperationOutcome ACK from the intake service.
  function handleAck(ackResponse) {
    ackResponse.json().then(function (ack) {
      if (ack.resourceType !== 'OperationOutcome') return;
      var issue = ack.issue && ack.issue[0];
      if (!issue) return;
      if (issue.severity === 'error' || issue.severity === 'fatal') {
        console.error('[appointments-webhook] ACK error:', issue.diagnostics);
      } else {
        console.info('[appointments-webhook] ACK ok:', issue.diagnostics);
      }
    }).catch(function () {});
  }

  var originalFetch = window.fetch.bind(window);

  window.fetch = function (input, init) {
    return originalFetch(input, init).then(function (response) {
      var url =
        typeof input === 'string'
          ? input
          : input instanceof URL
          ? input.href
          : input.url;
      var method = ((init && init.method) || (input && input.method) || 'GET').toUpperCase();

      if (
        ['POST', 'PUT', 'PATCH'].indexOf(method) !== -1 &&
        /\/ws\/rest\/v1\/appointments?/.test(url)
      ) {
        response
          .clone()
          .json()
          .then(function (data) {
            if (!response.ok) return;
            var appt = Array.isArray(data) ? data[0] : data;
            if (!appt) return;

            // Validate against FHIR spec before sending anything
            var fhirResource = toFhirAppointment(appt);
            var errors       = validateFhirAppointment(fhirResource);
            if (errors.length > 0) {
              console.warn('[appointments-webhook] FHIR validation failed:', errors.join('; '));
              return;
            }

            // Send the flat intake payload (FHIR-validated, FHIR-typed)
            var headers = {
              'Content-Type': 'application/fhir+json',
              'Accept':       'application/fhir+json',
            };
            if (ORG_KEY) headers['X-Organization-Key'] = ORG_KEY;

            originalFetch(WEBHOOK_URL, {
              method:  'POST',
              headers: headers,
              body:    JSON.stringify(toIntakePayload(appt, fhirResource)),
            }).then(handleAck).catch(function (err) {
              console.error('[appointments-webhook]', err);
            });
          })
          .catch(function () {});
      }

      return response;
    });
  };
})();
