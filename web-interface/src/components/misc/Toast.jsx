import {Slide, ToastContainer} from "react-toastify";
import React from "react";

export default function Toast() {
  // "light" is also right in dark mode: dark.css overrides the colors of this theme.
  return <ToastContainer
    position="bottom-center"
    autoClose={5000}
    hideProgressBar={false}
    newestOnTop={false}
    closeOnClick
    rtl={false}
    pauseOnFocusLoss
    draggable
    pauseOnHover
    theme="light"
    transition={Slide}
  />
}