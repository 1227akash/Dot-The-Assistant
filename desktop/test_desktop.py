import ctypes
import unittest
from dot_desktop import ACTIONS, Address, address, frames

class Protocol(unittest.TestCase):
    def test_address(self):
        self.assertEqual(ctypes.sizeof(Address), 30)
        self.assertEqual(address("03:00:00:AA:BB:CC").address, 0x030000AABBCC)
        with self.assertRaises(ValueError):
            address("wrong")
    def test_packets(self):
        chunks = [b"DO", b"T35\nnext\nca", b"lc\n"]
        self.assertEqual(list(frames(chunks)), ["next", "calc"])
        self.assertEqual(set(frames([b"DOT35\n"] + [(x+"\n").encode() for x in ACTIONS])), ACTIONS)
    def test_reject(self):
        for raw in [b"lock\n", b"DOT35\ncmd\n", b"DOT35\ncalc", b"x"*20]:
            with self.assertRaises(ValueError):
                list(frames([raw]))
