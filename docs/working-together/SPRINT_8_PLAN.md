# Sprint 8 plan: UC07's radiographs as DICOM

**Status:** plan, written 2026-12-27. No slice has started. It was sprint 7 until 2027-01-02. It now follows [sprint 7](SPRINT_7_PLAN.md), which builds the sign-in that 1.2 and 2.1 need. The list that stood here before is now in the [backlog](BACKLOG.md).

**Goal:** a dentist's system retrieves UC07's radiographs from this server as DICOM, and Linda, Joe's guardian, sees them and gets her messages.

UC07's test data has the DICOM files and their addresses. This server can not hand them out yet.

## Slice 1. From dentist to dentist

| # | Work | Done when |
|---|---|---|
| 1.1 | A DICOMweb service (WADO-RS) that serves UC07's three radiographs | A DICOM viewer shows each image, retrieved with the UIDs in its `ImagingStudy` |
| 1.2 | SMART authorization for a practice: Backend Services (`system/ImagingStudy.rs`), and the capability `smart-imaging-access` in the discovery document | No image without a token |
| 1.3 | This server as the receiver: it retrieves a partner's DICOM images, and the ARex copies if that fails | Both ways are in the build |

## Slice 2. Linda

| # | Work | Done when |
|---|---|---|
| 2.1 | SMART App Launch for her app (`patient/ImagingStudy.rs`). It was planned for January 2027 | A token for one patient does not open another's |
| 2.2 | Her three messages, from UC07's `Subscription` | A test app gets each message once |
| 2.3 | Optional: a share link for the radiographs ([`shlink-dicom`](https://github.com/jmandel/shlink-dicom)). A draft by its author, not part of an HL7 guide | The link opens in the author's viewer. No real link or key is in a repository |

SMART Imaging Access is a draft (0.1.0). It does not cover how two organizations come to trust each other, nor import into the receiver's own archive.
