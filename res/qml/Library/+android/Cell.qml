import QtQuick
import "../Theme"

Rectangle {
    id: root

    Drag.dragType: Drag.None
    anchors.fill: parent
    color: selected ? Theme.librarySelection : (row % 2 == 0 ? Theme.libraryStripe : Theme.libraryPaper)

    Rectangle {
        id: border

        color: Theme.libraryDaylight ? "#c7d5e5" : Theme.darkGray2
        width: 1

        anchors {
            bottom: parent.bottom
            right: parent.right
            top: parent.top
        }
    }
}
