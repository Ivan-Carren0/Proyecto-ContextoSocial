const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const scriptPath = path.join(__dirname, "../../main/resources/static/js/location-preference.js");
const script = fs.readFileSync(scriptPath, "utf8");

function createElement({ checked = false, disabled = false, value = "" } = {}) {
    const listeners = new Map();
    return {
        checked,
        disabled,
        value,
        textContent: "",
        addEventListener(name, callback) {
            listeners.set(name, callback);
        },
        trigger(name) {
            listeners.get(name)?.();
        },
    };
}

function createHarness(geolocation, locationEnabled = false) {
    const requestButton = createElement();
    const enabledInput = createElement({ checked: locationEnabled, disabled: !locationEnabled });
    const latitudeInput = createElement();
    const longitudeInput = createElement();
    const status = createElement();
    const document = {
        querySelector(selector) {
            return selector === "[data-location-request]" ? requestButton : status;
        },
        getElementById(id) {
            return {
                locationEnabled: enabledInput,
                approximateLatitude: latitudeInput,
                approximateLongitude: longitudeInput,
            }[id] ?? null;
        },
    };

    vm.runInNewContext(script, { document, navigator: { geolocation } });
    return { requestButton, enabledInput, latitudeInput, longitudeInput, status };
}

test("does not request location automatically and leaves the manual flow available when unsupported", () => {
    const harness = createHarness(undefined);

    assert.equal(harness.enabledInput.disabled, true);
    assert.equal(harness.enabledInput.checked, false);
    harness.requestButton.trigger("click");

    assert.match(harness.status.textContent, /puedes continuar con tu comuna manual/i);
    assert.equal(harness.enabledInput.checked, false);
    assert.equal(harness.latitudeInput.value, "");
    assert.equal(harness.longitudeInput.value, "");
});

test("permission denial or geolocation failure leaves registration usable without coordinates", () => {
    const harness = createHarness({
        getCurrentPosition(success, failure) {
            failure({ code: 1 });
        },
    });

    harness.requestButton.trigger("click");

    assert.equal(harness.requestButton.disabled, false);
    assert.equal(harness.enabledInput.disabled, true);
    assert.equal(harness.enabledInput.checked, false);
    assert.equal(harness.latitudeInput.value, "");
    assert.equal(harness.longitudeInput.value, "");
    assert.match(harness.status.textContent, /puedes continuar sin ella/i);
});

test("successful explicit request enables the preference and sends coordinates for server rounding", () => {
    const harness = createHarness({
        getCurrentPosition(success) {
            success({ coords: { latitude: -38.73504, longitude: -72.58606 } });
        },
    });

    harness.requestButton.trigger("click");

    assert.equal(harness.enabledInput.disabled, false);
    assert.equal(harness.enabledInput.checked, true);
    assert.equal(harness.latitudeInput.value, "-38.73504");
    assert.equal(harness.longitudeInput.value, "-72.58606");
    assert.doesNotMatch(harness.status.textContent, /-38\.73504|-72\.58606/);
});

test("turning location off clears coordinate inputs while keeping the commune field outside this script", () => {
    const harness = createHarness(undefined, true);
    harness.latitudeInput.value = "-38.74";
    harness.longitudeInput.value = "-72.59";
    harness.enabledInput.checked = false;

    harness.enabledInput.trigger("change");

    assert.equal(harness.latitudeInput.value, "");
    assert.equal(harness.longitudeInput.value, "");
    assert.match(harness.status.textContent, /comuna manual/i);
});
