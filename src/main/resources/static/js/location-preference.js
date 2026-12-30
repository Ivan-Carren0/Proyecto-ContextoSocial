(() => {
    const requestButton = document.querySelector("[data-location-request]");
    const enabledInput = document.getElementById("locationEnabled");
    const latitudeInput = document.getElementById("approximateLatitude");
    const longitudeInput = document.getElementById("approximateLongitude");
    const status = document.querySelector("[data-location-status]");

    if (!requestButton || !enabledInput || !latitudeInput || !longitudeInput || !status) {
        return;
    }

    const clearCoordinates = () => {
        latitudeInput.value = "";
        longitudeInput.value = "";
    };

    enabledInput.addEventListener("change", () => {
        if (!enabledInput.checked) {
            clearCoordinates();
            status.textContent = "La ubicación aproximada se eliminará al guardar. Puedes continuar con tu comuna manual.";
        }
    });

    requestButton.addEventListener("click", () => {
        if (!navigator.geolocation) {
            status.textContent = "Este navegador no ofrece geolocalización. Puedes continuar con tu comuna manual.";
            return;
        }

        const hadStoredLocationEnabled = enabledInput.checked;
        requestButton.disabled = true;
        status.textContent = "Solicitando permiso de ubicación…";
        const locationFailed = () => {
            requestButton.disabled = false;
            status.textContent = hadStoredLocationEnabled
                ? "No se obtuvo una ubicación nueva. La ubicación guardada no cambia."
                : "No se obtuvo la ubicación. Puedes continuar sin ella y usar la comuna manual.";
        };
        try {
            navigator.geolocation.getCurrentPosition((position) => {
                latitudeInput.value = String(position.coords.latitude);
                longitudeInput.value = String(position.coords.longitude);
                enabledInput.disabled = false;
                enabledInput.checked = true;
                requestButton.disabled = false;
                status.textContent = "Ubicación recibida. Se guardará de forma aproximada al guardar el formulario.";
            }, locationFailed, { enableHighAccuracy: false, maximumAge: 0, timeout: 10000 });
        } catch {
            locationFailed();
        }
    });
})();
