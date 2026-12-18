import numeral from "numeral";
import {toast} from "react-toastify";

export default function bulkDeleteAction({selection, noun, nounPlural = undefined, consequence = undefined,
                                          deleteSelected, deleteMatching, onDeleted}) {

  const plural = nounPlural ? nounPlural : noun + "s";

  const done = (count) => {
    selection.clear();

    if (count > 0) {
      toast.success(numeral(count).format("0,0") + " " + (count === 1 ? noun : plural) + " deleted.");
    } else {
      toast.info("Nothing was deleted.");
    }

    onDeleted();
  }

  return {
    label: "Delete",
    onSelected: (e) => {
      e.preventDefault();

      if (!confirm("Really delete the selected " + plural + "?" + (consequence ? " " + consequence : ""))) {
        return;
      }

      deleteSelected(selection.selected, done);
    },
    onMatching: (e) => {
      e.preventDefault();

      if (!confirm("Really delete all " + plural + " that match the current filters and time range? This also "
          + "affects " + plural + " on other pages of the list and cannot be undone.")) {
        return;
      }

      deleteMatching(done);
    }
  }

}
