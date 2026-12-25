#pragma once

#include <QDir>
#include <QHash>
#include <QSqlDatabase>
#include <QSqlQuery>
#include <QStandardItem>

#include "track/bpm.h"
#include "track/keyutils.h"

namespace mixxx {

struct FolderAnalysis {
    double bpm = 0;
    QString key;

    static QHash<QString, FolderAnalysis> read(
            const QSqlDatabase& database, const QString& directory) {
        QHash<QString, FolderAnalysis> result;
        QSqlQuery query(database);
        query.setForwardOnly(true);
        query.prepare(QStringLiteral(
                "SELECT t.location, l.bpm, l.key, l.key_id FROM track_locations t "
                "JOIN library l ON l.location = t.id "
                "WHERE t.directory = ? AND l.mixxx_deleted = 0"));
        query.addBindValue(QDir::cleanPath(directory));
        if (query.exec()) {
            while (query.next()) {
                result.insert(query.value(0).toString(),
                        FolderAnalysis{query.value(1).toDouble(),
                                KeyUtils::keyFromKeyTextAndIdFields(
                                        query.value(2), query.value(3))
                                        .toString()});
            }
        }
        return result;
    }

    void apply(QStandardItem* pBpm, QStandardItem* pKey) const {
        if (mixxx::Bpm::isValidValue(bpm)) {
            pBpm->setText(mixxx::Bpm::displayValueText(bpm));
            pBpm->setToolTip(pBpm->text());
            pBpm->setData(bpm, Qt::UserRole);
        }
        if (!key.isEmpty()) {
            pKey->setText(key);
            pKey->setToolTip(key);
            pKey->setData(key, Qt::UserRole);
        }
    }
};

} // namespace mixxx
