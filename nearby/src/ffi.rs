use crate::{request_json, MAX_REQUEST_BYTES};
use std::ffi::{c_char, CStr, CString};
use std::panic::{catch_unwind, AssertUnwindSafe};
use zeroize::Zeroize;

/// Android calls the same bounded dispatcher as the desktop pipe bridge.
/// Requests and responses contain secret material, so this API never logs them.
#[no_mangle]
pub unsafe extern "C" fn monica_nearby_request(input: *const c_char) -> *mut c_char {
    if input.is_null() {
        return std::ptr::null_mut();
    }
    let Ok(request) = CStr::from_ptr(input).to_str() else {
        return std::ptr::null_mut();
    };
    let Ok(mut response) = catch_unwind(AssertUnwindSafe(|| request_json(request))) else {
        return std::ptr::null_mut();
    };
    if response.len() > MAX_REQUEST_BYTES {
        response.zeroize();
        return std::ptr::null_mut();
    }
    CString::new(response)
        .map(CString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "C" fn monica_nearby_free(response: *mut c_char) {
    if !response.is_null() {
        CString::from_raw(response).into_bytes_with_nul().zeroize();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ffi_round_trip_returns_dispatcher_json_and_can_be_released() {
        let request = CString::new("{\"operation\":\"unknown\"}").unwrap();
        let response = unsafe { monica_nearby_request(request.as_ptr()) };
        assert!(!response.is_null());
        let decoded = unsafe { CStr::from_ptr(response) }.to_str().unwrap();
        let decoded_json: serde_json::Value = serde_json::from_str(decoded).unwrap();
        assert_eq!(decoded_json["ok"], false);
        unsafe { monica_nearby_free(response) };
    }

    #[test]
    fn ffi_rejects_null_input_and_accepts_null_release() {
        assert!(unsafe { monica_nearby_request(std::ptr::null()) }.is_null());
        unsafe { monica_nearby_free(std::ptr::null_mut()) };
    }
}
