import { render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { describe, expect, it, vi } from "vitest";
import { api } from "../api/client";
import type { Pest } from "../api/contracts";
import { PestDetailsPage } from "./PestDetailsPage";

vi.mock("../api/client", () => ({ api: { pest: vi.fn() } }));

const beetle: Pest = {
  id: "20000000-0000-0000-0000-000000000098",
  slug: "beetle",
  commonName: "Beetle",
  scientificName: "Coleoptera",
  description: "General beetle group.",
  kind: "GENERAL_INSECT",
  affectedCrops: [],
  affectedCropCategories: [
    "Cereals & grains (Rice, Corn, Wheat)",
    "Fiber & row crops (Cotton)",
  ],
  guidance: null,
  generalGuidance: {
    harmSummary: "Most beetles are harmless, though some damage crops.",
    safeRemoval: ["Sweep carefully and release outside."],
    seekExpertHelpWhen: ["Large infestation is observed."],
    sourceName: "University Extension",
    sourceUrl: "https://example.test/beetle",
    lastVerifiedAt: "2026-08-26",
  },
};

describe("PestDetailsPage", () => {
  it("renders likely affected crop chips for general insects", async () => {
    vi.mocked(api.pest).mockResolvedValue(beetle);
    render(
      <MemoryRouter initialEntries={[`/pests/${beetle.id}`]}>
        <Routes><Route path="/pests/:pestId" element={<PestDetailsPage />} /></Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByRole("heading", { name: "Beetle" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Likely affected crops" })).toBeInTheDocument();
    expect(screen.getByText("Cereals & grains (Rice, Corn, Wheat)")).toBeInTheDocument();
    expect(screen.getByText("Fiber & row crops (Cotton)")).toBeInTheDocument();
  });
});
