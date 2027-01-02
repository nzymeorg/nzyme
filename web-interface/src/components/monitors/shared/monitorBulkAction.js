import numeral from "numeral";
import {toast} from "react-toastify";
import {refusalMessage} from "./MonitorFormat";

const counted = (count) => numeral(count).format("0,0") + " " + (count === 1 ? "monitor" : "monitors");

export default function monitorBulkAction({label, selectedLabel = undefined, question = null, selection, targets,
                                           apply, done, onChanged}) {

  const finish = (selectedCount, affected) => {
    const unchanged = selectedCount - affected;

    if (affected > 0) {
      toast.success(done(counted(affected)) + (unchanged > 0 ? " " + counted(unchanged) + " not changed." : ""));
    } else {
      toast.info("Nothing was changed.");
    }

    selection.clear();
    onChanged();
  }

  return {
    label: label,
    selectedLabel: selectedLabel,
    onSelected: (e) => {
      e.preventDefault();

      if (question && !confirm(question)) {
        return;
      }

      const selectedCount = selection.selected.length;
      const sent = targets();

      if (sent.length === 0) {
        finish(selectedCount, 0);
        return;
      }

      apply(sent, (result) => finish(selectedCount, result.affected), (error) => {
        toast.error(refusalMessage(error, "The monitors could not be changed."));
        onChanged();
      });
    }
  }

}
