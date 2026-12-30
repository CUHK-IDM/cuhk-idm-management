import copy
import ipaddress
import json
import unittest
from unittest.mock import patch

import restore_network as net


def network(role, number):
    return dict(Name=f"{net.PROJECT}_{role}", Driver="bridge", Id=str(number) * 64,
                Internal=role == "private", Options={}, Containers={},
                Labels={"com.docker.compose.project": net.PROJECT, "com.docker.compose.network": role},
                IPAM={"Config": [{"Subnet": f"172.{number}.0.0/16", "Gateway": f"172.{number}.0.1"}]})


class NetworkRestoreTest(unittest.TestCase):
    def setUp(self):
        self.nets = [network("edge", 29), network("private", 28)]
        self.routes = [{"dst": "default"}]
        self.addresses = {}
        self.writes = []
        mock = patch.object(net, "run", self.command)
        mock.start()
        self.addCleanup(mock.stop)

    def command(self, *args):
        if args[0] == "/usr/bin/docker":
            return json.dumps(self.nets)
        if "route" in args:
            return json.dumps(self.routes)
        if "link" in args:
            return json.dumps([{"linkinfo": {"info_kind": "bridge"}}])
        if "addr" in args:
            return json.dumps([{"addr_info": self.addresses.get(args[-1], [])}])
        self.assertEqual(args[:4], (net.IP, "-4", "address", "add"))
        self.writes.append(args)
        address = ipaddress.ip_interface(args[4])
        self.addresses[args[-1]] = [{"local": str(address.ip), "prefixlen": address.network.prefixlen}]
        return ""

    def test_restore_only_missing_and_idempotent(self):
        self.assertEqual(net.restore(), 2)
        self.assertFalse(self.writes)
        self.assertEqual(net.restore(True), 0)
        self.assertEqual([cmd[4] for cmd in self.writes], ["172.29.0.1/16", "172.28.0.1/16"])
        self.assertEqual(net.restore(True), 0)
        self.assertEqual(len(self.writes), 2)
        self.addresses.pop(self.writes[1][-1])
        self.assertEqual(net.restore(True), 0)
        self.assertEqual(len(self.writes), 3)

    def test_conflicts_never_overwrite(self):
        self.routes.append({"dst": "172.28.0.0/20"})
        with self.assertRaises(ValueError):
            net.restore(True)
        self.routes.pop()
        self.addresses["br-" + "28"*6] = [{"local": "172.28.0.8", "prefixlen": 16}]
        with self.assertRaises(ValueError):
            net.restore(True)
        self.assertFalse(self.writes)

    def test_wrong_project_or_gateway(self):
        original = copy.deepcopy(self.nets[1])
        for change in [dict(Labels={}), dict(Internal=False), dict(Driver="other"),
                       dict(Containers={"a": {"Name": "not-management"}}),
                       dict(IPAM={"Config": [{"Subnet": "172.27.0.0/16", "Gateway": "172.28.0.1"}]})]:
            self.nets[1] = {**original, **change}
            with self.assertRaises(ValueError):
                net.restore(True)
        self.assertFalse(self.writes)


if __name__ == "__main__":
    unittest.main()
