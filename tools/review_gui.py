"""Desktop editor for the wiki review spreadsheet."""

import argparse
import csv
import json
import os
import sys
import tempfile
import tkinter as tk
import webbrowser
from collections import Counter
from pathlib import Path
from tkinter import filedialog, messagebox, simpledialog, ttk

from catalog_sources import PET_CATEGORY
from review_csv import FIELDS, LEGACY_FIELDS, parse_decision, safe_text, user_text


EDITABLE = ("include", "npcIds", "freeToPlay", "mergeInto", "reviewReason", "overrideReason")
FREE_TEXT = ("reviewReason", "overrideReason")
STATUSES = ("Pending", "All", "Included", "Excluded", "Shared IDs", "Pending without hints")
ANY_HINT = "Any hint"
ANY_CATEGORY = "Any category"
FREE_TO_PLAY_CATEGORIES = {"Category:Free-to-play NPCs", "Category:Free-to-play monsters"}


def category_name(category):
    return category.replace("Category:", "", 1)


class ReviewSheet:
    def __init__(self, path):
        self.path = Path(path)
        with self.path.open(encoding="utf-8-sig", newline="") as source:
            reader = csv.DictReader(source)
            if reader.fieldnames not in (FIELDS, LEGACY_FIELDS):
                raise ValueError("This is not a review spreadsheet (unexpected columns)")
            self.fields = reader.fieldnames
            self.rows = list(reader)
        if any(None in row or None in row.values() for row in self.rows):
            raise ValueError("Malformed CSV row")
        self.categories = [frozenset(json.loads(row["categories"] or "[]")) for row in self.rows]
        self.stamp = self._stamp()
        self.dirty = False

    def _stamp(self):
        status = self.path.stat()
        return status.st_mtime_ns, status.st_size

    def values(self, index):
        row = self.rows[index]
        return {key: user_text(row[key]) if key in FREE_TEXT else row[key] for key in EDITABLE}

    def apply(self, index, values):
        """Validate and store a decision. Returns False if nothing changed."""
        if values == self.values(index):
            return False
        row = self.rows[index]
        extracted = [int(part) for part in row["suggestedIds"].split(",") if part.strip()]
        decision = parse_decision(values, extracted, row["pageId"])
        for key in EDITABLE:
            value = decision.get(key, "")
            if key == "include" or (key == "freeToPlay" and key in decision):
                value = "" if value is None else "yes" if value else "no"
            elif key == "npcIds":
                value = ", ".join(map(str, value))
            elif key in FREE_TEXT:
                value = safe_text(value)
            row[key] = str(value)
        self.dirty = True
        return True

    def bulk_apply(self, indexes, include, reason, overwrite):
        """Include or exclude many pages. Returns (number changed, [(title, why it was skipped)])."""
        if not reason.strip():
            raise ValueError("A review reason is required")
        target = "yes" if include else "no"
        changed, skipped = 0, []
        for index in indexes:
            row = self.rows[index]
            current = row["include"].strip().lower()
            current = {"true": "yes", "false": "no"}.get(current, current)
            if current == target or (current and not overwrite):
                continue
            values = self.values(index)
            values.update(include=target, reviewReason=reason.strip())
            if include:
                if PET_CATEGORY in self.categories[index]:
                    skipped.append((user_text(row["title"]), "pets are never unlocks"))
                    continue
                values["npcIds"] = values["npcIds"] or row["suggestedIds"]
                free = row["suggestedFreeToPlay"] == "yes" or self.categories[index] & FREE_TO_PLAY_CATEGORIES
                values["freeToPlay"] = values["freeToPlay"] or ("yes" if free else "no")
            try:
                changed += self.apply(index, values)
            except ValueError as error:
                skipped.append((user_text(row["title"]), str(error)))
        return changed, skipped

    def shared_id_conflicts(self):
        """NPC IDs claimed by several included pages that are not merged; these block a catalog build."""
        owners = {}
        for row in self.rows:
            if row["include"].strip().lower() in ("yes", "true") and not row["mergeInto"].strip():
                for npc_id in row["npcIds"].split(","):
                    owners.setdefault(npc_id.strip(), []).append(user_text(row["title"]))
        return {npc_id: titles for npc_id, titles in owners.items() if len(titles) > 1}

    def category_counts(self, status, hint, search):
        counts = Counter()
        for index in range(len(self.rows)):
            if self.matches(index, status, hint, search):
                counts.update(self.categories[index])
        return counts

    def matches(self, index, status, hint, search, category=ANY_CATEGORY):
        row = self.rows[index]
        if category != ANY_CATEGORY and category not in self.categories[index]:
            return False
        include = row["include"].strip().lower()
        if status == "Pending" and include:
            return False
        if status == "Included" and include not in ("yes", "true"):
            return False
        if status == "Excluded" and include not in ("no", "false"):
            return False
        if status == "Shared IDs" and row.get("sharedNpcIds", "") in ("", "[]"):
            return False
        if status == "Pending without hints" and (include or row["reviewHints"]):
            return False
        if hint != ANY_HINT and hint not in row["reviewHints"].split(", "):
            return False
        search = search.strip().lower()
        return not search or any(search in row[key].lower()
                                 for key in ("title", "pageId", "npcIds", "suggestedIds", "categories"))

    def save(self):
        if self._stamp() != self.stamp:
            raise ValueError("The CSV changed on disk since it was opened. Reopen it before saving.")
        handle, temporary = tempfile.mkstemp(dir=self.path.parent, suffix=".tmp")
        try:
            with os.fdopen(handle, "w", encoding="utf-8-sig", newline="") as output:
                writer = csv.DictWriter(output, fieldnames=self.fields, lineterminator="\n")
                writer.writeheader()
                writer.writerows(self.rows)
            os.replace(temporary, self.path)
        finally:
            if os.path.exists(temporary):
                os.remove(temporary)
        self.stamp = self._stamp()
        self.dirty = False


def describe(row):
    lines = [f"Page ID {row['pageId']}    Revision {row['revisionId']}",
             f"Review hints: {row['reviewHints'] or 'none'}",
             f"Suggested IDs: {row['suggestedIds'] or 'none'}",
             f"Suggested free-to-play: {row['suggestedFreeToPlay'] or 'unknown'}", ""]
    shared = json.loads(row.get("sharedNpcIds") or "[]")
    if shared:
        lines.append("SHARED NPC IDS")
        for item in shared:
            others = ", ".join(f"{page['title']} ({page['pageId']})" for page in item["otherPages"])
            lines.append(f"  {item['npcId']}: also on {others}")
        lines.append("")
    lines.append("INFOBOX VARIANTS")
    for variant in json.loads(row["variantContext"] or "[]"):
        extra = "".join(f"  {key}={variant[key]}" for key in ("version", "members", "removal") if variant.get(key))
        lines.append(f"  {variant.get('field', 'id')}: {variant.get('value', '')}{extra}")
    lines += ["", "CATEGORIES"]
    lines += ["  " + category_name(category) for category in json.loads(row["categories"] or "[]")]
    return "\n".join(lines)


class CategoryPicker(tk.Toplevel):
    def __init__(self, parent, counts, choose):
        super().__init__(parent)
        self.title("Filter by category")
        self.geometry("480x560")
        self.transient(parent)
        self.counts = counts
        self.choose = choose
        self.shown = []
        self.query = tk.StringVar()
        entry = ttk.Entry(self, textvariable=self.query)
        entry.pack(fill="x", padx=8, pady=8)
        ttk.Label(self, text="Counts follow the current status, hint and search filters.").pack(padx=8, anchor="w")
        frame = ttk.Frame(self, padding=8)
        frame.pack(fill="both", expand=True)
        self.listbox = tk.Listbox(frame, activestyle="dotbox")
        scroll = ttk.Scrollbar(frame, command=self.listbox.yview)
        self.listbox.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        self.listbox.pack(side="left", fill="both", expand=True)
        self.query.trace_add("write", lambda *_: self.fill())
        self.listbox.bind("<Double-Button-1>", lambda _: self.accept())
        self.bind("<Return>", lambda _: self.accept())
        self.bind("<Escape>", lambda _: self.destroy())
        entry.bind("<Down>", lambda _: self.listbox.focus_set())
        self.fill()
        entry.focus_set()
        self.grab_set()

    def fill(self):
        query = self.query.get().strip().lower()
        self.shown = sorted((category for category in self.counts if query in category_name(category).lower()),
                            key=lambda category: category_name(category).lower())
        self.listbox.delete(0, "end")
        for category in self.shown:
            self.listbox.insert("end", f"{category_name(category)}  ({self.counts[category]})")
        if self.shown:
            self.listbox.selection_set(0)
            self.listbox.activate(0)

    def accept(self):
        selection = self.listbox.curselection()
        if selection:
            category = self.shown[selection[0]]
            self.destroy()
            self.choose(category)


class ReviewApp:
    def __init__(self, root, sheet):
        self.root = root
        self.sheet = sheet
        self.current = None
        self.status = tk.StringVar(value=STATUSES[0])
        self.hint = tk.StringVar(value=ANY_HINT)
        self.search = tk.StringVar()
        self.category = ANY_CATEGORY
        self.category_label = tk.StringVar(value=ANY_CATEGORY)
        self.message = tk.StringVar()
        self.form = {key: tk.StringVar() for key in EDITABLE}
        root.geometry("1200x780")
        root.minsize(900, 600)
        self._build()
        root.protocol("WM_DELETE_WINDOW", self.close)
        root.bind("<Control-s>", lambda _: self.save())
        root.bind("<Control-Return>", lambda _: self.apply_and_next())
        root.bind("<Control-b>", lambda _: self.open_wiki())
        for variable in (self.status, self.hint, self.search):
            variable.trace_add("write", lambda *_: self.populate())
        self.populate()

    def _build(self):
        bar = ttk.Frame(self.root, padding=6)
        bar.pack(fill="x")
        ttk.Label(bar, text="Show").pack(side="left")
        ttk.Combobox(bar, textvariable=self.status, values=STATUSES, state="readonly",
                     width=22).pack(side="left", padx=4)
        hints = sorted({hint for row in self.sheet.rows for hint in row["reviewHints"].split(", ") if hint})
        ttk.Combobox(bar, textvariable=self.hint, values=[ANY_HINT, *hints], state="readonly",
                     width=32).pack(side="left", padx=4)
        ttk.Label(bar, text="Search").pack(side="left", padx=(12, 4))
        ttk.Entry(bar, textvariable=self.search, width=30).pack(side="left")
        ttk.Button(bar, text="Save (Ctrl+S)", command=self.save).pack(side="right")
        ttk.Label(self.root, textvariable=self.message, padding=(6, 2)).pack(side="bottom", fill="x")

        categories = ttk.Frame(self.root, padding=(6, 0, 6, 6))
        categories.pack(fill="x")
        ttk.Button(categories, text="Choose category...", command=self.choose_category).pack(side="left")
        ttk.Button(categories, text="Clear category",
                   command=lambda: self.set_category(ANY_CATEGORY)).pack(side="left", padx=4)
        ttk.Label(categories, textvariable=self.category_label).pack(side="left", padx=8)

        panes = ttk.PanedWindow(self.root, orient="horizontal")
        panes.pack(fill="both", expand=True, padx=6)
        left = ttk.Frame(panes)
        panes.add(left, weight=2)
        bulk = ttk.Frame(left)
        bulk.pack(side="bottom", fill="x", pady=6)
        ttk.Button(bulk, text="Select all shown (Ctrl+A)", command=self.select_all).pack(side="left")
        ttk.Button(bulk, text="Include selected", command=lambda: self.bulk(True)).pack(side="left", padx=4)
        ttk.Button(bulk, text="Exclude selected", command=lambda: self.bulk(False)).pack(side="left")
        self.tree = ttk.Treeview(left, columns=("title", "include", "hints"), show="headings",
                                 selectmode="extended")
        for column, text, width in (("title", "Page", 220), ("include", "Include", 60), ("hints", "Hints", 180)):
            self.tree.heading(column, text=text)
            self.tree.column(column, width=width, stretch=column != "include")
        scroll = ttk.Scrollbar(left, command=self.tree.yview)
        self.tree.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        self.tree.pack(side="left", fill="both", expand=True)
        self.tree.bind("<<TreeviewSelect>>", self.select)
        self.tree.bind("<Control-a>", lambda _: self.select_all())

        right = ttk.Frame(panes, padding=(8, 0))
        panes.add(right, weight=3)
        header = ttk.Frame(right)
        header.pack(fill="x")
        self.title = ttk.Label(header, text="Select a page", font=("Segoe UI", 14, "bold"))
        self.title.pack(side="left")
        ttk.Button(header, text="Open wiki (Ctrl+B)", command=self.open_wiki).pack(side="right")

        form = ttk.LabelFrame(right, text="Decision", padding=8)
        form.pack(side="bottom", fill="x", pady=6)
        form.columnconfigure(1, weight=1)
        for line, (key, label) in enumerate((
                ("include", "Include"), ("npcIds", "NPC IDs"), ("freeToPlay", "Free-to-play"),
                ("mergeInto", "Merge into page ID"), ("reviewReason", "Review reason"),
                ("overrideReason", "Override reason"))):
            ttk.Label(form, text=label).grid(row=line, column=0, sticky="w", padx=(0, 8), pady=2)
            if key in ("include", "freeToPlay"):
                choices = ttk.Frame(form)
                choices.grid(row=line, column=1, sticky="w")
                options = [("Yes", "yes"), ("No", "no"), ("Pending" if key == "include" else "Unset", "")]
                for text, value in options:
                    ttk.Radiobutton(choices, text=text, value=value,
                                    variable=self.form[key]).pack(side="left", padx=(0, 12))
            else:
                ttk.Entry(form, textvariable=self.form[key]).grid(row=line, column=1, sticky="ew", pady=2)
        ttk.Button(form, text="Use suggested", command=self.use_suggested).grid(row=1, column=2, padx=(6, 0))
        ttk.Button(form, text="Apply and next (Ctrl+Enter)", command=self.apply_and_next).grid(
            row=6, column=1, sticky="e", pady=(6, 0))

        details = ttk.Frame(right)
        details.pack(fill="both", expand=True, pady=(6, 0))
        self.details = tk.Text(details, wrap="word", height=10, font=("Consolas", 10), state="disabled")
        detail_scroll = ttk.Scrollbar(details, command=self.details.yview)
        self.details.configure(yscrollcommand=detail_scroll.set)
        detail_scroll.pack(side="right", fill="y")
        self.details.pack(side="left", fill="both", expand=True)
        self.details.tag_configure("category", foreground="#0645ad", underline=True)
        self.details.tag_bind("category", "<Button-1>", self.click_category)
        self.details.tag_bind("category", "<Enter>", lambda _: self.details.configure(cursor="hand2"))
        self.details.tag_bind("category", "<Leave>", lambda _: self.details.configure(cursor=""))

    def click_category(self, event):
        line = self.details.index(f"@{event.x},{event.y}").split(".")[0]
        name = self.details.get(f"{line}.0", f"{line}.end").strip()
        self.set_category("Category:" + name)

    def choose_category(self):
        counts = self.sheet.category_counts(self.status.get(), self.hint.get(), self.search.get())
        CategoryPicker(self.root, counts, self.set_category)

    def set_category(self, category):
        self.category = category
        self.category_label.set(category if category == ANY_CATEGORY else "Category: " + category_name(category))
        self.populate()

    def select_all(self):
        self.tree.selection_set(self.tree.get_children())
        return "break"

    def bulk(self, include):
        action = "Include" if include else "Exclude"
        indexes = [int(item) for item in self.tree.selection()]
        if not indexes:
            messagebox.showinfo(action, "Select one or more pages first.", parent=self.root)
            return
        if not self.leave_current():
            return
        target = ("yes", "true") if include else ("no", "false")
        pending = opposite = 0
        for index in indexes:
            decided = self.sheet.rows[index]["include"].strip().lower()
            pending += not decided
            opposite += bool(decided) and decided not in target
        if not pending + opposite:
            messagebox.showinfo(action, f"Every selected page is already {action.lower()}d.", parent=self.root)
            return
        overwrite = False
        if opposite:
            overwrite = messagebox.askyesnocancel(
                "Change earlier decisions?",
                f"{opposite} selected pages have the opposite decision.\n\n"
                f"Yes: change them too.\nNo: only {action.lower()} the {pending} pending pages.",
                parent=self.root)
            if overwrite is None or not pending + (opposite if overwrite else 0):
                return
        count = pending + (opposite if overwrite else 0)
        default = f"Bulk {action.lower()}"
        if self.category != ANY_CATEGORY:
            default += ": " + category_name(self.category)
        reason = simpledialog.askstring(f"{action} {count} pages", f"Review reason for {count} pages:",
                                        initialvalue=default, parent=self.root)
        if reason is None:
            return
        try:
            changed, skipped = self.sheet.bulk_apply(indexes, include, reason, overwrite)
        except ValueError as error:
            messagebox.showerror(action, str(error), parent=self.root)
            return
        if self.current is not None:
            self.show(self.current)
        self.populate()
        report = f"{action}d {changed} pages. Press Ctrl+S to save."
        if skipped:
            report += f"\n\nSkipped {len(skipped)}:\n" + "\n".join(f"{title}: {why}" for title, why in skipped[:10])
        conflicts = self.sheet.shared_id_conflicts() if include else {}
        if conflicts:
            report += (f"\n\n{len(conflicts)} NPC IDs are now on more than one included page. "
                       "Merge or exclude those before building the catalog:\n")
            report += "\n".join(f"{npc_id}: {', '.join(titles)}" for npc_id, titles in list(conflicts.items())[:10])
        messagebox.showinfo(action, report, parent=self.root)

    def list_values(self, index):
        row = self.sheet.rows[index]
        return user_text(row["title"]), row["include"] or "pending", row["reviewHints"]

    def populate(self):
        self.tree.delete(*self.tree.get_children())
        status, hint, search = self.status.get(), self.hint.get(), self.search.get()
        for index in range(len(self.sheet.rows)):
            if self.sheet.matches(index, status, hint, search, self.category):
                self.tree.insert("", "end", iid=str(index), values=self.list_values(index))
        if self.current is not None and self.tree.exists(str(self.current)):
            self.tree.selection_set(str(self.current))
            self.tree.see(str(self.current))
        self.update_status()

    def update_status(self):
        reviewed = sum(bool(row["include"].strip()) for row in self.sheet.rows)
        unsaved = "  |  UNSAVED CHANGES" if self.sheet.dirty else ""
        self.message.set(f"{len(self.tree.get_children())} shown  |  {len(self.tree.selection())} selected  |  "
                         f"{reviewed} of "
                         f"{len(self.sheet.rows)} reviewed  |  {self.sheet.path}{unsaved}")

    def select(self, _event=None):
        self.update_status()
        selection = self.tree.selection()
        if not selection:
            return
        focus = self.tree.focus()
        item = focus if focus in selection else selection[0]
        # Keep the open page while it stays part of a multi-selection made with "select all".
        if int(item) == self.current or (focus not in selection and str(self.current) in selection):
            return
        if not self.leave_current():
            if self.tree.exists(str(self.current)):
                self.tree.selection_set(str(self.current))
            else:
                self.tree.selection_remove(*selection)
            return
        self.show(int(item))

    def show(self, index):
        self.current = index
        row = self.sheet.rows[index]
        self.title.configure(text=user_text(row["title"]))
        for key, value in self.sheet.values(index).items():
            self.form[key].set(value)
        self.details.configure(state="normal")
        self.details.delete("1.0", "end")
        text = describe(row)
        self.details.insert("1.0", text)
        lines = text.split("\n")
        for line in range(lines.index("CATEGORIES") + 2, len(lines) + 1):
            self.details.tag_add("category", f"{line}.2", f"{line}.end")
        self.details.configure(state="disabled")

    def form_values(self):
        return {key: variable.get() for key, variable in self.form.items()}

    def apply(self):
        if self.current is None:
            return True
        try:
            changed = self.sheet.apply(self.current, self.form_values())
        except ValueError as error:
            messagebox.showerror("Invalid decision", str(error), parent=self.root)
            return False
        if changed:
            for key, value in self.sheet.values(self.current).items():
                self.form[key].set(value)
            if self.tree.exists(str(self.current)):
                self.tree.item(str(self.current), values=self.list_values(self.current))
            self.update_status()
        return True

    def leave_current(self):
        if self.current is None or self.form_values() == self.sheet.values(self.current):
            return True
        answer = messagebox.askyesnocancel("Unapplied edits", "Apply your edits to this page?", parent=self.root)
        if answer is None:
            return False
        return self.apply() if answer else True

    def apply_and_next(self):
        if self.current is None or not self.apply():
            return
        item = str(self.current)
        following = self.tree.next(item) if self.tree.exists(item) else next(iter(self.tree.get_children()), "")
        if following:
            self.tree.focus(following)
            self.tree.selection_set(following)
            self.tree.see(following)

    def use_suggested(self):
        if self.current is None:
            return
        row = self.sheet.rows[self.current]
        self.form["npcIds"].set(row["suggestedIds"])
        if row["suggestedFreeToPlay"]:
            self.form["freeToPlay"].set(row["suggestedFreeToPlay"])

    def open_wiki(self):
        if self.current is not None:
            url = self.sheet.rows[self.current]["wikiUrl"]
            if url.startswith("https://oldschool.runescape.wiki/"):
                webbrowser.open(url)

    def save(self):
        if not self.apply():
            return False
        try:
            self.sheet.save()
        except (OSError, ValueError) as error:
            messagebox.showerror("Save failed", f"{error}\n\nClose the file if it is open in Excel.",
                                 parent=self.root)
            return False
        self.update_status()
        return True

    def close(self):
        if not self.leave_current():
            return
        if self.sheet.dirty:
            answer = messagebox.askyesnocancel("Unsaved changes", "Save before closing?", parent=self.root)
            if answer is None or (answer and not self.save()):
                return
        self.root.destroy()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", nargs="?", type=Path, help="Review spreadsheet to edit in place")
    args = parser.parse_args()
    root = tk.Tk()
    root.title("Dead Gielinor review")
    root.withdraw()
    path = args.csv or filedialog.askopenfilename(filetypes=[("Review spreadsheet", "*.csv")])
    if not path:
        root.destroy()
        return 0
    try:
        ReviewApp(root, ReviewSheet(path))
    except (OSError, KeyError, ValueError, csv.Error) as error:
        messagebox.showerror("Could not open review", str(error))
        print(f"Could not open review: {error}", file=sys.stderr)
        root.destroy()
        return 1
    root.deiconify()
    root.mainloop()
    return 0


if __name__ == "__main__":
    sys.exit(main())
