from __future__ import annotations

import ctypes
from ctypes import CFUNCTYPE, POINTER, Structure, byref, c_long, c_void_p, cast

import pytest

from wasapi_ctypes import _vtbl, com_this


class FakeComObject(Structure):
    _fields_ = [("lpVtbl", POINTER(c_void_p))]


_KEEPALIVE: list[object] = []


def _make_fake_com():
    proto = CFUNCTYPE(c_long, c_void_p)

    @proto
    def query_interface(this):
        return 0

    @proto
    def add_ref(this):
        return 7

    @proto
    def release(this):
        return 6

    vtbl = (c_void_p * 3)()
    vtbl[0] = cast(query_interface, c_void_p)
    vtbl[1] = cast(add_ref, c_void_p)
    vtbl[2] = cast(release, c_void_p)
    obj = FakeComObject()
    obj.lpVtbl = cast(vtbl, POINTER(c_void_p))
    _KEEPALIVE.extend([query_interface, add_ref, release, vtbl, obj])
    return obj


def test_old_double_index_vtable_pattern_raises():
    obj = _make_fake_com()
    punk = ctypes.pointer(obj)
    with pytest.raises(TypeError, match="not subscriptable"):
        cast(punk, POINTER(c_void_p))[0][2]


def test_vtbl_calls_fake_com_through_pointer_int_and_c_void_p():
    obj = _make_fake_com()
    punk = ctypes.pointer(obj)
    add_ref = _vtbl(punk, 1, c_long)
    assert add_ref(com_this(punk)) == 7

    addr = ctypes.addressof(obj)
    release = _vtbl(addr, 2, c_long)
    assert release(com_this(addr)) == 6

    as_void = c_void_p(addr)
    query = _vtbl(as_void, 0, c_long)
    assert query(com_this(as_void)) == 0
