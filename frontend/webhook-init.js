(function () {
  var WEBHOOK_URL = '${APPOINTMENT_WEBHOOK_URL}';
  var ORG_KEY = '${APPOINTMENT_ORGANIZATION_KEY}';

  if (!WEBHOOK_URL) return;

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
            // Response is an array; take the first (and only) entry
            var appt = Array.isArray(data) ? data[0] : data;
            if (!appt) return;
            var resolvedUrl = WEBHOOK_URL;
            var headers = { 'Content-Type': 'application/json' };
            if (ORG_KEY) headers['X-Organization-Key'] = ORG_KEY;
            var patient = appt.patient || {};
            var extensions = appt.extensions || {};
            var payload = {
              appointmentUuid: appt.uuid || '',
              patientUuid:     patient.uuid || '',
              patientName:     patient.name || '',
              patientPhone:    patient.phone || patient.phoneNumber || '0123456789',
              patientEmail:    extensions.patientEmailDefined
                                 ? (patient.email || 'test@test.com')
                                 : 'test@test.com',
              startDateTime:   appt.startDateTime
                                 ? new Date(appt.startDateTime).toISOString()
                                 : '',
              status:          appt.status || '',
              location:        (appt.location && appt.location.name) || '',
              instructions:    appt.comments || '',
            };
            originalFetch(resolvedUrl, {
              method: 'POST',
              headers: headers,
              body: JSON.stringify(payload),
            }).catch(function (err) {
              console.error('[appointments-webhook]', err);
            });
          })
          .catch(function () {});
      }

      return response;
    });
  };
})();
