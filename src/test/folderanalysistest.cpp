#include <gtest/gtest.h>

#include "library/browse/folderanalysis.h"

class FolderAnalysisTest : public testing::Test {
  protected:
    void SetUp() override {
        m_db = QSqlDatabase::addDatabase(QStringLiteral("QSQLITE"), QStringLiteral("folder-test"));
        m_db.setDatabaseName(QStringLiteral(":memory:"));
        ASSERT_TRUE(m_db.open());
        QSqlQuery query(m_db);
        ASSERT_TRUE(query.exec(QStringLiteral(
                "CREATE TABLE track_locations(id INTEGER PRIMARY KEY, "
                "location TEXT, directory TEXT)")));
        ASSERT_TRUE(query.exec(QStringLiteral(
                "CREATE TABLE library(location INTEGER, bpm REAL, "
                "key TEXT, key_id INTEGER, mixxx_deleted INTEGER)")));
        ASSERT_TRUE(query.exec(QStringLiteral(
                "INSERT INTO track_locations VALUES "
                "(1, '/Music/a.flac', '/Music'), (2, '/USB/a.flac', '/USB'), "
                "(3, '/USB/hidden.flac', '/USB')")));
        ASSERT_TRUE(query.exec(QStringLiteral(
                "INSERT INTO library VALUES "
                "(1, 123.5, '3A', NULL, 0), (2, 97.2, '', 1, 0), (3, 120, '5A', NULL, 1)")));
    }

    void TearDown() override {
        m_db = QSqlDatabase();
        QSqlDatabase::removeDatabase(QStringLiteral("folder-test"));
    }

    QSqlDatabase m_db;
};

TEST_F(FolderAnalysisTest, UsesFullPathAndPreservesFileTagsWhenAnalysisIsIncomplete) {
    const auto usb = mixxx::FolderAnalysis::read(m_db, QStringLiteral("/USB/"));
    ASSERT_EQ(1, usb.size());
    const auto analysis = usb.value(QStringLiteral("/USB/a.flac"));
    QStandardItem bpm;
    QStandardItem key;
    analysis.apply(&bpm, &key);
    EXPECT_EQ(QStringLiteral("97.2"), bpm.text());
    EXPECT_DOUBLE_EQ(97.2, bpm.data(Qt::UserRole).toDouble());
    EXPECT_EQ(KeyUtils::keyFromKeyTextAndIdFields(QString(), 1).toString(), key.text());
    EXPECT_FALSE(key.text().isEmpty());

    const auto local = mixxx::FolderAnalysis::read(m_db, QStringLiteral("/Music"));
    local.value(QStringLiteral("/Music/a.flac")).apply(&bpm, &key);
    EXPECT_EQ(QStringLiteral("123.5"), bpm.text());
    EXPECT_EQ(QStringLiteral("3A"), key.text());
    mixxx::FolderAnalysis{0, QStringLiteral("5A")}.apply(&bpm, &key);
    EXPECT_EQ(QStringLiteral("123.5"), bpm.text());
    EXPECT_EQ(QStringLiteral("5A"), key.text());
    mixxx::FolderAnalysis{115, QString()}.apply(&bpm, &key);
    EXPECT_EQ(QStringLiteral("5A"), key.text());
}
