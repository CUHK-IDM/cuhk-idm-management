#!/usr/bin/python3 -I
"""Restore missing IPv4 gateways on Management's two Docker bridges after cloud-init."""
import argparse
import ipaddress
import json
import subprocess
import sys

PROJECT = "cuhkidm-management"
NETWORKS = ("edge", "private")
IP = "/usr/sbin/ip"


def run(*args):
    return subprocess.check_output(args, text=True, timeout=10)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def bridge(net, role):
    labels = net.get("Labels") or {}
    require(net["Name"] == PROJECT + "_" + role and net["Driver"] == "bridge"
            and labels.get("com.docker.compose.project") == PROJECT
            and labels.get("com.docker.compose.network") == role
            and net["Internal"] == (role == "private"), f"unexpected Docker network: {role}")
    require(not net.get("Options"), f"nonstandard bridge options: {role}")
    require(all(c["Name"].startswith(PROJECT + "-") for c in (net.get("Containers") or {}).values()),
            f"unrelated container attached to {role}")
    device = "br-" + net["Id"][:12]
    links = json.loads(run(IP, "-j", "-d", "link", "show", "dev", device))
    require(len(links) == 1 and links[0].get("linkinfo", {}).get("info_kind") == "bridge",
            f"missing bridge: {device}")
    config = [c for c in net["IPAM"]["Config"] if ipaddress.ip_network(c["Subnet"]).version == 4]
    require(len(config) == 1, f"expected one IPv4 subnet: {role}")
    subnet = ipaddress.IPv4Network(config[0]["Subnet"])
    gateway = ipaddress.IPv4Address(config[0]["Gateway"])
    private = ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")
    require(any(subnet.subnet_of(ipaddress.ip_network(s)) for s in private)
            and gateway in subnet and gateway not in (subnet.network_address, subnet.broadcast_address),
            f"unexpected gateway in {role}")
    return device, ipaddress.IPv4Interface((gateway, subnet.prefixlen))


def plan():
    nets = json.loads(run("/usr/bin/docker", "network", "inspect", *(PROJECT + "_" + r for r in NETWORKS)))
    require(len(nets) == len(NETWORKS), "missing Docker network")
    bridges = [bridge(net, role) for net, role in zip(nets, NETWORKS)]
    require(not bridges[0][1].network.overlaps(bridges[1][1].network), "overlapping Docker networks")
    routes = json.loads(run(IP, "-j", "-4", "route", "show", "table", "main"))
    changes = []
    for device, address in bridges:
        rows = json.loads(run(IP, "-j", "-4", "addr", "show", "dev", device))
        existing = [a for row in rows for a in row["addr_info"]]
        if existing:
            require(any(a["local"] == str(address.ip) and a["prefixlen"] == address.network.prefixlen
                        for a in existing), f"unexpected IPv4 address on {device}, refusing to replace it")
            continue
        for route in routes:
            if route["dst"] != "default":
                require(not ipaddress.ip_network(route["dst"], strict=False).overlaps(address.network),
                        f"route conflict for {device}")
        changes.append((device, address))
    return changes


def restore(apply=False):
    changes = plan()
    if not changes:
        print("Management bridge gateways already present")
    for device, address in changes:
        if not apply:
            print(f"Missing {address} on {device} (dry run)")
            continue
        # Recheck after planning. Never flush existing addresses or replace routes.
        require((device, address) in plan(), "network changed while checking")
        run(IP, "-4", "address", "add", str(address), "dev", device)
        print(f"Restored {address} on {device}")
    if apply:
        require(not plan(), "bridge still missing a gateway")
    return 0 if apply or not changes else 2


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="add missing gateways (default: check only)")
    try:
        sys.exit(restore(parser.parse_args().apply))
    except (ValueError, KeyError, OSError, subprocess.SubprocessError) as exc:
        sys.exit(f"Management bridge check failed: {exc}")
