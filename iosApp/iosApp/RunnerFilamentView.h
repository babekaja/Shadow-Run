#import <UIKit/UIKit.h>

@class SharedRunnerGame;

NS_ASSUME_NONNULL_BEGIN

@interface RunnerFilamentView : UIView
- (instancetype)initWithGame:(SharedRunnerGame *)game
                     onReady:(void (^)(void))onReady
                     onError:(void (^)(NSString *))onError NS_SWIFT_NAME(init(game:onReady:onError:));
@end

NS_ASSUME_NONNULL_END
