# PDF preview dependencies

The desktop application uses Apache PDFBox 3.0.8 to preview local PDF attachments. Android uses the system `PdfRenderer` API; PDFBox is a `desktopMain` dependency only.

PDFBox, FontBox and PDFBox IO are distributed under Apache License 2.0. The dependency also uses Apache Commons Logging. The original PDFBox license and notice are bundled in `composeApp/src/commonMain/composeResources/files/licenses/pdfbox-LICENSE.txt` and `pdfbox-NOTICE.txt`; the license includes the notices for bundled third-party font data and other components. Dependency JARs retain their own `META-INF/LICENSE` and `META-INF/NOTICE` entries.

Upstream: https://pdfbox.apache.org/ — https://repo.maven.apache.org/maven2/org/apache/pdfbox/pdfbox/3.0.8/

The viewer renders one page at a time with a 2048-pixel longest edge and accepts files within the existing 32 MiB local attachment bound. It closes the parsed document before clearing its source bytes. It does not execute PDF scripts or submit forms; external opening remains an explicit separate action.

Shared attachment previews also display UTF-8 text up to 1 MiB and the first frame of PNG, JPEG, WebP, GIF and BMP images. Images use the existing 64-million-source-pixel limit and are reduced to a 2048-pixel longest edge. Other image codecs, password-protected PDFs and invalid files show an error while retaining save and external-open actions. These limits apply to in-app display, not to a claim that all PDF documents have bounded parsing memory or that every Android/OEM image codec is reproduced on desktop.
