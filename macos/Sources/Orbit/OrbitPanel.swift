import SwiftUI
import OrbitCore

struct OrbitPanel: View {
    @ObservedObject var store: OrbitStore

    var body: some View {
        VStack(spacing: 0) {
            ForEach(store.visible) { provider in
                if provider != store.visible.first { TicketDivider() }
                ServiceRow(provider: provider, store: store)
                    .padding(.horizontal, 19)
                    .padding(.vertical, 13)
            }
        }
        .frame(width: 360)
        .fixedSize()
        .foregroundStyle(Color.ink)
        .backgroundPreferenceValue(TicketDivider.Cutouts.self) { dividers in
            TicketPaper(dividers: dividers)
        }
        .environment(\.colorScheme, .light)
    }
}
