"""Nova Desktop Agent - LAN-only networking helpers (no third-party modules)."""
import ipaddress
import socket


# Only real local networks. Documentation ranges and public addresses are not
# local, even though ipaddress marks some of them "private".
LAN_V4 = [ipaddress.ip_network(net) for net in (
    "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8",
    "169.254.0.0/16", "100.64.0.0/10",
)]
LAN_V6 = [ipaddress.ip_network(net) for net in ("::1/128", "fe80::/10", "fc00::/7")]


def is_lan_address(address):
    if not address:
        return False
    text = address
    if text.startswith("::ffff:"):
        text = text[7:]
    try:
        ip = ipaddress.ip_address(text)
    except ValueError:
        return False
    networks = LAN_V4 if ip.version == 4 else LAN_V6
    return any(ip in network for network in networks)


def lan_addresses():
    found = []
    seen = set()

    def add(address):
        if address and address not in seen and is_lan_address(address):
            seen.add(address)
            found.append(address)

    try:
        host = socket.gethostname()
        for info in socket.getaddrinfo(host, None, socket.AF_INET):
            add(info[4][0])
    except OSError:
        pass
    # The route to a public address tells us the interface address without
    # sending a packet (UDP connect does not put anything on the wire).
    for probe in ("8.8.8.8", "1.1.1.1"):
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            try:
                sock.connect((probe, 80))
                add(sock.getsockname()[0])
            finally:
                sock.close()
        except OSError:
            pass
    return found


def resolve_bind_host(bind):
    if bind and bind != "auto":
        return bind
    addresses = lan_addresses()
    for address in addresses:
        if not address.startswith("169.254."):
            return address
    return addresses[0] if addresses else "127.0.0.1"
