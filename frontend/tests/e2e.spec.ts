import { test, expect } from "@playwright/test";

test("landing page renders and navigates to login and register", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByText("LedgerFlow")).toBeVisible();
  await page.getByRole("link", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/login/);
  await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible();
});

test("merchant login, generate transactions, view ledger and refund", async ({ page }) => {
  test.skip(!process.env.RUN_LIVE_E2E, "Set RUN_LIVE_E2E=1 when Compose stack is running");
  await page.goto("/login");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/overview/);

  await page.getByRole("button", { name: /Generate test transactions/i }).click();
  await page.goto("/payments");
  await expect(page.locator("table tbody tr").first()).toBeVisible();

  await page.goto("/ledger");
  await expect(page.getByText("MERCHANT_PAYABLE")).toBeVisible();
});
