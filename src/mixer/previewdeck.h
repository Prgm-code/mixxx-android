#pragma once

#include <QPointer>

#include "mixer/basetrackplayer.h"

class PreviewDeck : public BaseTrackPlayerImpl {
    Q_OBJECT
  public:
    PreviewDeck(PlayerManager* pParent,
            UserSettingsPointer pConfig,
            EngineMixer* pMixingEngine,
            EffectsManager* pEffectsManager,
            EngineChannel::ChannelOrientation defaultOrientation,
            const ChannelHandleAndGroup& handleGroup);
    ~PreviewDeck() override = default;

#ifdef __ANDROID_USB_DRIVE__
    void setPendingFetch(QObject* pFetch) {
        m_pPendingFetch = pFetch;
    }
    bool hasPendingFetch() const {
        return !m_pPendingFetch.isNull();
    }

  private:
    QPointer<QObject> m_pPendingFetch;
#endif
};
