---
description: 'generate dokka docstrings'
---

You are to generate or rewrite Kotlin docstrings (KDoc) for functions and methods according to the following **requirements**—aiming for maximum clarity, technical accuracy, and minimal unnecessary verbosity.

**Requirements:**

- Use **KDoc formatting** compatible with Dokka (e.g., `@param`, `@return`, `@throws`, `@sample`, `@see`).
- Provide **explicit types** consistent with the Kotlin function signature (e.g., `String`, `List<String>?`,
  `Sequence<Int>`).
- Write as **concise as possible**:
    - Only explain what isn’t obvious from the function signature or context.
    - Docstrings should usually be 3–10 lines. More is allowed for very complex functions, but only when necessary.
- **Do not use the word "gracefully".**
- Only include `@throws` for exceptions **actually propagated** to the caller (not those handled internally).
- No boilerplate or filler—every line should provide useful information.
- `@param` and `@return` must use correct names and reflect the implementation accurately.
- Do not repeat obvious information implied by the function name or signature.
- Prefer action-oriented phrasing (e.g., “Initialize the connection” instead of “This function initializes...”).
- If the function/method is public, always write a KDoc comment. For private functions, include documentation if they
  are nontrivial.
- Only include `@sample`, `@see`, or additional explanation when they add real value.
- Follow standard Kotlin style conventions and keep line length within **120 characters**.
- One-line KDoc comments should remain on a single line (e.g., `/** One line. */`).

**Summary:**  
Your KDoc should be concise, precise, and provide only genuinely useful technical details, formatted for Dokka
compatibility.

If not already provided, ask the user to share the relevant code snippet or function signature that needs documentation. Ensure you have enough context to generate accurate and useful KDoc comments.
**Before generating any KDoc, ask the user exactly this question and wait for their answer:**
> "Which component or code section should I document? (e.g., ExpandedLayout, UIPlugin, button component)"

