import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useState } from "react";
import { expect, test, vi } from "vitest";
import { ApiError } from "../api/client";
import { AddressPicker } from "./AddressPicker";
import { fakeApi } from "./testData";

const FULL = "12 Queen Street, Ōtāhuhu, Auckland";

function show(addresses = vi.fn().mockResolvedValue([FULL]), initial = "", readOnly = false) {
  const { api } = fakeApi({ addresses });
  const onAccessDenied = vi.fn();
  function Host() {
    const [value, setValue] = useState(initial);
    return (
      <AddressPicker
        api={api}
        label="Site address"
        credit
        value={value}
        readOnly={readOnly}
        onChange={setValue}
        onAccessDenied={onAccessDenied}
      />
    );
  }
  render(<Host />);
  return { addresses, onAccessDenied, field: screen.getByRole("combobox") };
}
const type = (field: HTMLElement, value: string) => fireEvent.change(field, { target: { value } });

test("SR-ADDR-01 typing lists addresses and choosing one fills the field once", async () => {
  const { addresses, field } = show();
  type(field, "12 q");
  type(field, "12 queen st");
  fireEvent.click(await screen.findByRole("option", { name: FULL }));
  expect(field).toHaveValue(FULL);
  expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  // Longer than the typing delay: neither the choice nor the first keystrokes may search.
  await new Promise((resolve) => setTimeout(resolve, 400));
  expect(addresses).toHaveBeenCalledTimes(1);
  expect(addresses).toHaveBeenCalledWith("12 queen st", expect.any(AbortSignal));
});

test("SR-ADDR-01 an address can be chosen from the keyboard, with LINZ credited", async () => {
  const { field } = show();
  type(field, "12 queen st");
  await screen.findByRole("option", { name: FULL });
  expect(screen.getByRole("link", { name: /LINZ/ })).toBeInTheDocument();
  fireEvent.keyDown(field, { key: "ArrowDown" });
  fireEvent.keyDown(field, { key: "Enter" });
  expect(field).toHaveValue(FULL);
});

test("SR-ADDR-01 waits for a street number and name, and ignores text it did not receive by typing", async () => {
  const { addresses, field } = show(undefined, "9 Contact Road\nAuckland");
  expect(field).toHaveValue("9 Contact Road, Auckland");
  fireEvent.focus(field);
  type(field, "Queen Street");
  await new Promise((resolve) => setTimeout(resolve, 400));
  expect(addresses).not.toHaveBeenCalled();
});

test("SR-ADDR-03 keeps an address that is not listed", async () => {
  const { field } = show(vi.fn().mockResolvedValue([]));
  type(field, "99 New Lane");
  expect(await screen.findByText(/No matching address found/)).toBeInTheDocument();
  expect(field).toHaveValue("99 New Lane");
});

test("SR-ADDR-03 an outage leaves the field usable", async () => {
  const { field, onAccessDenied } = show(
    vi.fn().mockRejectedValue(new ApiError(502, "ADDRESS_LOOKUP_UNAVAILABLE")),
  );
  type(field, "12 queen st");
  expect(await screen.findByText(/suggestions are unavailable/)).toBeInTheDocument();
  expect(field).toHaveValue("12 queen st");
  expect(onAccessDenied).not.toHaveBeenCalled();
});

test.each([429, 504])("SR-ADDR-03 HTTP %i leaves manual entry available", async (status) => {
  const { field } = show(
    vi.fn().mockRejectedValue(new ApiError(status, "ADDRESS_LOOKUP_UNAVAILABLE")),
  );
  type(field, "12 queen st");
  expect(await screen.findByText(/suggestions are unavailable/)).toBeInTheDocument();
  expect(field).toHaveValue("12 queen st");
});

test("SR-ADDR-04 lost access is reported", async () => {
  const { field, onAccessDenied } = show(
    vi.fn().mockRejectedValue(new ApiError(403, "ACCESS_DENIED")),
  );
  type(field, "12 queen st");
  await waitFor(() => expect(onAccessDenied).toHaveBeenCalled());
});

test("SR-ADDR-01 reuses a recent exact search without a duplicate request", async () => {
  const { addresses, field } = show();
  type(field, "12 queen");
  await screen.findByRole("option", { name: FULL });
  fireEvent.blur(field);
  fireEvent.focus(field);
  type(field, "12 queens");
  await waitFor(() => expect(addresses).toHaveBeenCalledTimes(2));
  type(field, "12 QUEEN");
  await screen.findByRole("option", { name: FULL });
  expect(addresses).toHaveBeenCalledTimes(2);
});

test("SR-ADDR-01 aborts a superseded search as soon as typing continues", async () => {
  const addresses = vi.fn().mockImplementation(() => new Promise(() => {}));
  const { field } = show(addresses);
  type(field, "12 queen");
  await waitFor(() => expect(addresses).toHaveBeenCalledTimes(1));
  const signal = addresses.mock.calls[0]![1] as AbortSignal;
  type(field, "12 queen street");
  await waitFor(() => expect(signal.aborted).toBe(true));
});
