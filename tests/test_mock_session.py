from skoda_scanner.session import DiagnosticSession
from skoda_scanner.protocols.obd import decode_obd_dtc
from skoda_scanner.protocols.uds import decode_uds_dtc


def test_decode_obd_dtc():
    assert decode_obd_dtc(bytes.fromhex("0301")) == "P0301"
    assert decode_obd_dtc(bytes.fromhex("0420")) == "P0420"


def test_decode_uds_dtc():
    assert decode_uds_dtc(bytes.fromhex("030100")) == "P030100"
    assert decode_uds_dtc(bytes.fromhex("042000")) == "P042000"


def test_mock_connect_vin_dtc_live():
    s = DiagnosticSession()
    info = s.connect_mock()
    assert info.mode == "mock"
    assert s.connected

    vin = s.read_vin()
    assert vin.startswith("TMB")

    dtcs = s.read_obd_dtcs()
    assert any(d.code == "P0301" for d in dtcs)

    uds = s.read_uds_dtcs()
    assert len(uds) >= 1

    live = s.read_live()
    names = {p.name for p in live}
    assert "Engine RPM" in names
    rpm = next(p for p in live if p.name == "Engine RPM")
    assert abs(rpm.value - 2000.0) < 0.1

    s.clear_obd_dtcs()
    assert s.read_obd_dtcs() == []

    # re-seed via new mock for UDS clear path
    s.connect_mock()
    s.clear_uds_dtcs()
    assert s.read_uds_dtcs() == []
    s.disconnect()


def test_mock_list_ecus():
    s = DiagnosticSession()
    s.connect_mock()
    # Mock answers any address; at least engine probe should succeed
    found = s.list_ecus()
    assert any(e.name.startswith("Engine") for e in found)
    s.disconnect()
