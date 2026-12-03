import Foundation

func check(_ condition: @autoclosure () -> Bool, _ message: String) {
    if !condition() { fatalError(message) }
}

let unrestricted = OfflineStore.networkConfiguration(unmeteredOnly: false)
check(unrestricted.allowsCellularAccess, "Unrestricted downloads should allow cellular")
check(unrestricted.allowsExpensiveNetworkAccess, "Unrestricted downloads should allow expensive networks")
let restricted = OfflineStore.networkConfiguration(unmeteredOnly: true)
check(!restricted.allowsCellularAccess, "Restricted downloads must disallow cellular")
check(!restricted.allowsExpensiveNetworkAccess, "Restricted downloads must disallow expensive networks")
check(!restricted.waitsForConnectivity, "Unavailable paths should fail instead of waiting indefinitely")
print("Download network policy configuration tests passed")
